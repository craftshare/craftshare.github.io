using System.Diagnostics;
using System.Security.Cryptography;

namespace CraftShare.Windows;

internal static class PlayitAgent
{
    private const string Version = "2.1.1";
    private const string DownloadUrl = "https://github.com/playit-cloud/playit-agent/releases/download/v2.1.1/playit-gui-windows-x86_64-signed.exe";
    private const string Sha256 = "7cabe089cdeea82eb8d033e58b236d2329bade666ffb25ad18dc63dfeb4689d0";
    private static Process? launched;

    public static async Task StartAsync(Action<string> log, Action<string> status, CancellationToken ct)
    {
        if (IsAlreadyRunning())
        {
            log("Playit is already running.");
            return;
        }

        string folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CraftShare", "playit");
        Directory.CreateDirectory(folder);
        string exe = Path.Combine(folder, "playit-agent.exe");
        if (!File.Exists(exe) || !await HasExpectedHashAsync(exe, ct))
        {
            status("Downloading the official Playit agent...");
            string temp = exe + ".download";
            using var http = new HttpClient { Timeout = TimeSpan.FromMinutes(3) };
            using var response = await http.GetAsync(DownloadUrl, HttpCompletionOption.ResponseHeadersRead, ct);
            response.EnsureSuccessStatusCode();
            await using (var input = await response.Content.ReadAsStreamAsync(ct))
            await using (var output = File.Create(temp))
                await input.CopyToAsync(output, 1024 * 1024, ct);
            if (!await HasExpectedHashAsync(temp, ct))
            {
                File.Delete(temp);
                throw new InvalidDataException("The Playit download did not match its published SHA-256 checksum.");
            }
            File.Move(temp, exe, overwrite: true);
        }

        status("Opening Playit...");
        launched = Process.Start(new ProcessStartInfo(exe) { UseShellExecute = true });
        await Task.Delay(TimeSpan.FromSeconds(2), ct);
        log("Opened the official Playit agent. Keep it running while your server is hosted.");
        log("If this is the first launch, complete Playit's claim prompt and create the Java/Bedrock tunnels once.");
    }

    private static bool IsAlreadyRunning()
    {
        try
        {
            return Process.GetProcessesByName("playitd").Length > 0
                || Process.GetProcessesByName("playit-gui-windows-x86_64-signed").Length > 0
                || Process.GetProcessesByName("playit-windows-x86_64").Length > 0;
        }
        catch { return false; }
    }

    private static async Task<bool> HasExpectedHashAsync(string file, CancellationToken ct)
    {
        if (!File.Exists(file)) return false;
        await using var input = File.OpenRead(file);
        byte[] hash = await SHA256.HashDataAsync(input, ct);
        return Convert.ToHexString(hash).Equals(Sha256, StringComparison.OrdinalIgnoreCase);
    }
}
