using System.Diagnostics;
using System.Text.RegularExpressions;

namespace CraftShare.Windows;

internal sealed class ServerHost : IAsyncDisposable
{
    private readonly CraftShareClient api;
    private readonly ServerStore store;
    private readonly ServerSettings settings;
    private readonly string username;
    private readonly Action<string> status;
    private readonly Action<string> log;
    private readonly SemaphoreSlim finishGate = new(1, 1);
    private Process? process;
    private CancellationTokenSource? heartbeatStop;
    private Task? heartbeatTask;
    private string lockSha = "";
    private bool stopping;
    private bool finished;

    public event Action? Finished;
    public bool IsRunning => process is { HasExited: false };

    public ServerHost(CraftShareClient api, ServerStore store, ServerSettings settings, string username, Action<string> status, Action<string> log)
    {
        this.api = api;
        this.store = store;
        this.settings = settings;
        this.username = username;
        this.status = status;
        this.log = log;
    }

    public async Task StartAsync(string publicAddress, bool acceptedEula, CancellationToken ct)
    {
        if (!acceptedEula) throw new InvalidOperationException("Accept the Minecraft EULA before hosting.");
        if (string.IsNullOrWhiteSpace(publicAddress)) throw new InvalidOperationException("Enter your Playit Java tunnel address first.");
        if (settings.Loader is not ("purpur" or "paper"))
            throw new InvalidOperationException("The Windows host currently supports Paper and Purpur server releases.");
        if (BuildInfo.MinecraftVersion != "all" && settings.Version != BuildInfo.MinecraftVersion)
            throw new InvalidOperationException($"This app build is for Minecraft {BuildInfo.MinecraftVersion}; this shared server uses {settings.Version}. Download the matching app build.");
        await EnsureServerFilesAsync(ct);
        string dir = store.ServerDirectory;
        File.WriteAllText(Path.Combine(dir, "eula.txt"), "eula=true\n");
        if (settings.Bedrock)
        {
            await PrepareBedrockAsync(ct);
            SetProperty(Path.Combine(dir, "server.properties"), "enforce-secure-profile", "false");
        }
        string geyserConfig = Path.Combine(dir, "plugins", "Geyser-Spigot", "config.yml");
        bool bootstrapGeyser = settings.Bedrock && !File.Exists(geyserConfig);
        if (settings.Bedrock && !bootstrapGeyser) ConfigureBedrock();

        lockSha = await api.AcquireHostLockAsync("", ct);
        store.MarkDirty();
        heartbeatStop = new CancellationTokenSource();
        heartbeatTask = HeartbeatAsync("", heartbeatStop.Token);
        try
        {
            status("Starting the shared server...");
            process = await LaunchAsync(ct);
            if (bootstrapGeyser)
            {
                status("Preparing Geyser and Floodgate...");
                await StopProcessAsync(process!, ct);
                process!.Dispose();
                ConfigureBedrock();
                process = await LaunchAsync(ct);
            }
        }
        catch
        {
            if (process is { HasExited: false }) await StopProcessAsync(process, CancellationToken.None);
            await StopHeartbeatAsync();
            try { if (lockSha.Length > 0) await api.DeleteLockAsync(lockSha, CancellationToken.None); } catch { }
            throw;
        }

        await StopHeartbeatAsync();
        lockSha = await api.PutLockAsync(publicAddress.Trim(), closing: false, stopped: false, ct);
        heartbeatStop = new CancellationTokenSource();
        heartbeatTask = HeartbeatAsync(publicAddress.Trim(), heartbeatStop.Token);
        _ = MonitorExitAsync(process!);
        status("Server is online. Keep the Playit agent running.");
    }

    public async Task StopAsync(CancellationToken ct)
    {
        await FinishAsync(gracefulStop: true, ct);
    }

    private async Task<Process> LaunchAsync(CancellationToken ct)
    {
        string dir = store.ServerDirectory;
        string jar = Path.Combine(dir, "cs-server.jar");
        string bundledJava = Path.Combine(AppContext.BaseDirectory, "java", "bin", "java.exe");
        string javaCommand = File.Exists(bundledJava) ? bundledJava : "java";
        var start = new ProcessStartInfo(javaCommand)
        {
            WorkingDirectory = dir,
            UseShellExecute = false,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            CreateNoWindow = true
        };
        start.ArgumentList.Add("-Xmx" + Math.Clamp(settings.Ram, 2, 32) + "G");
        start.ArgumentList.Add("-jar");
        start.ArgumentList.Add(jar);
        start.ArgumentList.Add("nogui");
        var p = new Process { StartInfo = start, EnableRaisingEvents = true };
        var ready = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        p.OutputDataReceived += (_, e) =>
        {
            if (e.Data is null) return;
            log("[server] " + e.Data);
            if (e.Data.Contains("Done (", StringComparison.Ordinal)) ready.TrySetResult(true);
        };
        p.ErrorDataReceived += (_, e) => { if (e.Data is not null) log("[server] " + e.Data); };
        if (!p.Start()) throw new InvalidOperationException("Java server did not start.");
        p.BeginOutputReadLine();
        p.BeginErrorReadLine();
        Task timeout = Task.Delay(TimeSpan.FromMinutes(6), ct);
        Task ended = p.WaitForExitAsync(ct);
        Task winner = await Task.WhenAny(ready.Task, timeout, ended);
        if (winner != ready.Task)
        {
            if (!p.HasExited) await StopProcessAsync(p, CancellationToken.None);
            throw new InvalidOperationException(winner == timeout ? "Server startup timed out. Check the console." : "Server exited before it finished starting.");
        }
        return p;
    }

    private async Task EnsureServerFilesAsync(CancellationToken ct)
    {
        string jar = Path.Combine(store.ServerDirectory, "cs-server.jar");
        if (File.Exists(jar) && new FileInfo(jar).Length > 1024 * 1024) return;
        status("Downloading the server runtime...");
        using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        string url;
        if (settings.Loader == "purpur")
            url = "https://api.purpurmc.org/v2/purpur/" + Uri.EscapeDataString(settings.Version) + "/latest/download";
        else
        {
            using var request = new HttpRequestMessage(HttpMethod.Get, "https://fill.papermc.io/v3/projects/paper/versions/" + Uri.EscapeDataString(settings.Version) + "/builds/latest");
            request.Headers.UserAgent.ParseAdd("CraftShare-Windows/1.0");
            using var metadata = await http.SendAsync(request, ct);
            metadata.EnsureSuccessStatusCode();
            using var doc = System.Text.Json.JsonDocument.Parse(await metadata.Content.ReadAsStringAsync(ct));
            url = doc.RootElement.GetProperty("downloads").GetProperty("server:default").GetProperty("url").GetString()
                ?? throw new InvalidDataException("Paper did not return a server download URL.");
        }
        using var response = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
        response.EnsureSuccessStatusCode();
        await using var input = await response.Content.ReadAsStreamAsync(ct);
        await using var output = File.Create(jar);
        await input.CopyToAsync(output, 1024 * 1024, ct);
    }

    private async Task PrepareBedrockAsync(CancellationToken ct)
    {
        string plugins = Path.Combine(store.ServerDirectory, "plugins");
        Directory.CreateDirectory(plugins);
        foreach (string name in new[] { "Geyser-Spigot.jar", "floodgate-spigot.jar" })
        {
            string jar = Path.Combine(plugins, name);
            string disabled = jar + ".disabled";
            if (!File.Exists(jar) && File.Exists(disabled)) File.Move(disabled, jar);
        }
        await DownloadIfMissingAsync("https://download.geysermc.org/v2/projects/geyser/versions/latest/builds/latest/downloads/spigot",
            Path.Combine(plugins, "Geyser-Spigot.jar"), ct);
        await DownloadIfMissingAsync("https://download.geysermc.org/v2/projects/floodgate/versions/latest/builds/latest/downloads/spigot",
            Path.Combine(plugins, "floodgate-spigot.jar"), ct);
        await File.WriteAllTextAsync(Path.Combine(plugins, ".craftshare-bedrock-managed"), "enabled\n", ct);
    }

    private async Task DownloadIfMissingAsync(string url, string path, CancellationToken ct)
    {
        if (File.Exists(path) && new FileInfo(path).Length > 100_000) return;
        status("Downloading " + Path.GetFileName(path) + "...");
        using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        using var response = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
        response.EnsureSuccessStatusCode();
        await using var input = await response.Content.ReadAsStreamAsync(ct);
        await using var output = File.Create(path);
        await input.CopyToAsync(output, 1024 * 1024, ct);
    }

    private void ConfigureBedrock()
    {
        string path = Path.Combine(store.ServerDirectory, "plugins", "Geyser-Spigot", "config.yml");
        if (!File.Exists(path)) throw new InvalidDataException("Geyser did not create its configuration file.");
        var lines = File.ReadAllLines(path).ToList();
        YamlValue(lines, "java", "auth-type", "floodgate");
        YamlValue(lines, "bedrock", "address", "0.0.0.0");
        YamlValue(lines, "bedrock", "port", "19132");
        File.WriteAllLines(path, lines);
    }

    private static void YamlValue(List<string> lines, string section, string key, string value)
    {
        int start = lines.FindIndex(x => Regex.IsMatch(x, "^" + Regex.Escape(section) + @":\s*(#.*)?$"));
        if (start < 0) { lines.Add(section + ":"); start = lines.Count - 1; }
        int end = lines.Count;
        for (int i = start + 1; i < lines.Count; i++)
            if (lines[i].Length > 0 && !char.IsWhiteSpace(lines[i][0]) && !lines[i].StartsWith('#')) { end = i; break; }
        string prefix = "  " + key + ":";
        for (int i = start + 1; i < end; i++)
            if (lines[i].TrimStart().StartsWith(key + ":", StringComparison.Ordinal)) { lines[i] = prefix + " " + value; return; }
        lines.Insert(end, prefix + " " + value);
    }

    private static void SetProperty(string path, string key, string value)
    {
        var lines = File.Exists(path) ? File.ReadAllLines(path).ToList() : new List<string>();
        int i = lines.FindIndex(x => x.StartsWith(key + "=", StringComparison.Ordinal));
        if (i >= 0) lines[i] = key + "=" + value; else lines.Add(key + "=" + value);
        File.WriteAllLines(path, lines);
    }

    private async Task HeartbeatAsync(string address, CancellationToken ct)
    {
        using var timer = new PeriodicTimer(TimeSpan.FromSeconds(45));
        try
        {
            while (await timer.WaitForNextTickAsync(ct))
                lockSha = await api.PutLockAsync(address, closing: false, stopped: false, ct);
        }
        catch (OperationCanceledException) { }
        catch (Exception e) { status("Host connection warning: " + e.Message); }
    }

    private async Task StopHeartbeatAsync()
    {
        if (heartbeatStop is null) return;
        await heartbeatStop.CancelAsync();
        if (heartbeatTask is not null) try { await heartbeatTask; } catch { }
        heartbeatStop.Dispose();
        heartbeatStop = null;
        heartbeatTask = null;
    }

    private async Task MonitorExitAsync(Process p)
    {
        try { await p.WaitForExitAsync(); }
        catch { }
        if (!stopping) await FinishAsync(gracefulStop: false, CancellationToken.None);
    }

    private async Task FinishAsync(bool gracefulStop, CancellationToken ct)
    {
        await finishGate.WaitAsync(ct);
        try
        {
            if (finished) return;
            stopping = true;
            if (gracefulStop && process is { HasExited: false }) await StopProcessAsync(process, ct);
            await StopHeartbeatAsync();
            if (process is not null)
            {
                try { await process.WaitForExitAsync(ct); } catch (InvalidOperationException) { }
            }
            status("Saving changed server files...");
            try
            {
                await store.SaveChangesAsync(ct);
                store.MarkClean();
            }
            finally
            {
                try { if (lockSha.Length > 0) await api.DeleteLockAsync(lockSha, ct); }
                catch (Exception e) { status("Server stopped; host lock will expire. " + e.Message); }
            }
            finished = true;
            status("Server stopped and saved.");
        }
        finally
        {
            finishGate.Release();
            Finished?.Invoke();
        }
    }

    private static async Task StopProcessAsync(Process p, CancellationToken ct)
    {
        if (p.HasExited) return;
        await p.StandardInput.WriteLineAsync("stop");
        try { await p.WaitForExitAsync(ct); }
        catch (OperationCanceledException) { throw; }
    }

    public async ValueTask DisposeAsync()
    {
        if (process is { HasExited: false })
        {
            try { await FinishAsync(gracefulStop: true, CancellationToken.None); }
            catch { try { process.Kill(entireProcessTree: true); } catch { } }
        }
        process?.Dispose();
        heartbeatStop?.Dispose();
        finishGate.Dispose();
    }
}
