using System.IO.Compression;
using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace CraftShare.Windows;

internal sealed class ServerStore
{
    private const int BucketCount = 256;
    private const string EmptyBucketHash = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private readonly CraftShareClient api;
    private readonly Action<string> status;
    private readonly string root;
    private readonly string serverDir;
    private readonly string stateDir;

    public ServerStore(CraftShareClient api, string tag, Action<string> status)
    {
        this.api = api;
        this.status = status;
        root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CraftShare", "servers", api.GroupKey, tag);
        serverDir = Path.Combine(root, "server");
        stateDir = Path.Combine(root, "sync");
    }

    public string ServerDirectory => serverDir;
    private string DirtyPath => Path.Combine(root, "dirty");

    public static void CleanupLocalStores(string groupKey, IEnumerable<string> listedTags)
    {
        string group = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CraftShare", "servers", groupKey);
        if (!Directory.Exists(group)) return;
        var keep = listedTags.ToHashSet(StringComparer.OrdinalIgnoreCase);
        foreach (string directory in Directory.EnumerateDirectories(group))
        {
            string tag = Path.GetFileName(directory);
            if (!keep.Contains(tag)) { Directory.Delete(directory, recursive: true); continue; }
            string[] recoveries = Directory.GetDirectories(directory, "recovery-*")
                .OrderByDescending(x => x, StringComparer.Ordinal).ToArray();
            foreach (string old in recoveries.Skip(1)) Directory.Delete(old, recursive: true);
        }
    }

    public void MarkDirty() => File.WriteAllText(DirtyPath, DateTimeOffset.UtcNow.ToString("O", CultureInfo.InvariantCulture));
    public void MarkClean() => File.Delete(DirtyPath);

    public async Task SetBedrockAsync(bool enabled, CancellationToken ct)
    {
        string metadata = Path.Combine(serverDir, "craftshare-server.json");
        using var doc = JsonDocument.Parse(await File.ReadAllTextAsync(metadata, ct));
        var values = new Dictionary<string, object?>();
        foreach (var property in doc.RootElement.EnumerateObject())
            values[property.Name] = property.Value.Clone();
        values["bedrock"] = enabled;
        await File.WriteAllTextAsync(metadata, JsonSerializer.Serialize(values), ct);
        string plugins = Path.Combine(serverDir, "plugins");
        string marker = Path.Combine(plugins, ".craftshare-bedrock-managed");
        if (enabled) Directory.CreateDirectory(plugins);
        if (!enabled && File.Exists(marker))
        {
            foreach (string name in new[] { "Geyser-Spigot.jar", "floodgate-spigot.jar" })
            {
                string path = Path.Combine(plugins, name);
                if (File.Exists(path)) File.Move(path, path + ".disabled", overwrite: true);
            }
            File.Delete(marker);
        }
        MarkDirty();
        await SaveChangesAsync(ct);
        MarkClean();
    }

    public async Task<ServerSettings> SyncAsync(CancellationToken ct)
    {
        Directory.CreateDirectory(serverDir);
        Directory.CreateDirectory(stateDir);
        bool dirtyRecovery = File.Exists(DirtyPath) && File.Exists(Path.Combine(serverDir, "craftshare-server.json"));
        using var release = await api.GetReleaseAsync(api.ServerTag, ct);
        var assets = ReadAssets(release.RootElement);
        var manifest = assets.Where(a => a.Name.StartsWith("m-", StringComparison.Ordinal))
            .OrderByDescending(a => a.CreatedAt, StringComparer.Ordinal).FirstOrDefault();
        if (dirtyRecovery)
        {
            bool remoteUnchanged = false;
            if (manifest is not null)
            {
                using var latest = JsonDocument.Parse(await api.DownloadAssetAsync(manifest.Id, ct));
                string[] remote = latest.RootElement.EnumerateArray().Select(x => x.GetString() ?? "").ToArray();
                remoteUnchanged = remote.SequenceEqual(ReadLocalHashes(), StringComparer.Ordinal);
            }
            else
            {
                remoteUnchanged = assets.Any(a => a.Name.StartsWith("server-", StringComparison.Ordinal))
                    && !File.Exists(Path.Combine(stateDir, "manifest.json"));
            }
            if (remoteUnchanged)
            {
                status("Recovering the previous local server session...");
                return await ReadSettingsAsync(ct, "Recovered local changes; they will upload when hosting stops.");
            }
            status("A newer shared save exists; preserving the interrupted local copy and downloading it.");
            foreach (string old in Directory.GetDirectories(root, "recovery-*")) Directory.Delete(old, recursive: true);
            string recovery = Path.Combine(root, "recovery-" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
            Directory.Move(serverDir, recovery);
            Directory.CreateDirectory(serverDir);
            File.Delete(Path.Combine(stateDir, "manifest.json"));
            File.Delete(Path.Combine(stateDir, "hash-cache.json"));
            foreach (string archive in Directory.EnumerateFiles(stateDir, "bucket-*.zip")) File.Delete(archive);
        }
        if (manifest is null)
        {
            var legacy = assets.Where(a => a.Name.StartsWith("server-", StringComparison.Ordinal))
                .OrderByDescending(a => a.CreatedAt, StringComparer.Ordinal).FirstOrDefault();
            if (legacy is null) throw new InvalidDataException("This shared server has no uploaded server files yet.");
            ClearServerDirectory();
            status("Downloading the first server snapshot...");
            string legacyPath = Path.Combine(stateDir, "initial-server.zip");
            await api.DownloadAssetToFileAsync(legacy.Id, legacyPath, ct);
            using var input = File.OpenRead(legacyPath);
            Extract(input, serverDir);
            File.Delete(Path.Combine(stateDir, "manifest.json"));
        }
        else
        {
            status("Checking shared server changes...");
            using var remoteDoc = JsonDocument.Parse(await api.DownloadAssetAsync(manifest.Id, ct));
            string[] remote = remoteDoc.RootElement.EnumerateArray().Select(x => x.GetString() ?? "").ToArray();
            bool hasLocalState = File.Exists(Path.Combine(stateDir, "manifest.json"));
            if (!hasLocalState) ClearServerDirectory();
            string[] local = ReadLocalHashes();
            if (local.Length > 0 && local.Length != remote.Length)
            {
                ClearServerDirectory();
                foreach (string archive in Directory.EnumerateFiles(stateDir, "bucket-*.zip")) File.Delete(archive);
                File.Delete(Path.Combine(stateDir, "manifest.json"));
                File.Delete(Path.Combine(stateDir, "hash-cache.json"));
                local = Array.Empty<string>();
            }
            var byName = assets.ToDictionary(a => a.Name, StringComparer.Ordinal);
            int count = Math.Max(remote.Length, local.Length);
            for (int i = 0; i < count; i++)
            {
                string oldHash = i < local.Length ? local[i] : "";
                string newHash = i < remote.Length ? remote[i] : "";
                if (oldHash == newHash) continue;
                string archivePath = Path.Combine(stateDir, $"bucket-{i}.zip");
                if (File.Exists(archivePath)) RemoveArchiveFiles(archivePath);
                if (newHash.Length > 0 && byName.TryGetValue("b-" + newHash + ".zip", out var asset))
                {
                    status($"Downloading server changes ({i + 1}/{count})...");
                    await api.DownloadAssetToFileAsync(asset.Id, archivePath, ct);
                    using var input = File.OpenRead(archivePath);
                    Extract(input, serverDir);
                }
                else if (newHash.Length > 0 && newHash != EmptyBucketHash)
                    throw new InvalidDataException("A server bucket is missing from the shared release; try again after the host finishes saving.");
            }
            SaveLocalHashes(remote);
        }

        File.Delete(DirtyPath);
        return await ReadSettingsAsync(ct, "Server is up to date.");
    }

    private async Task<ServerSettings> ReadSettingsAsync(CancellationToken ct, string finalStatus)
    {
        string settingsPath = Path.Combine(serverDir, "craftshare-server.json");
        if (!File.Exists(settingsPath)) throw new InvalidDataException("The shared release is missing craftshare-server.json.");
        using var settingsDoc = JsonDocument.Parse(await File.ReadAllTextAsync(settingsPath, ct));
        var settings = new ServerSettings(JsonUtil.String(settingsDoc.RootElement, "loader", "purpur"),
            JsonUtil.String(settingsDoc.RootElement, "version", "26.4.1"), JsonUtil.Int(settingsDoc.RootElement, "ram", 4),
            JsonUtil.Bool(settingsDoc.RootElement, "bedrock"));
        status(finalStatus);
        return settings;
    }

    public async Task SaveChangesAsync(CancellationToken ct)
    {
        status("Checking which server files changed...");
        using var release = await api.GetReleaseAsync(api.ServerTag, ct);
        string releaseId = JsonUtil.ValueText(release.RootElement, "id");
        var assets = ReadAssets(release.RootElement);
        var manifestAsset = assets.Where(a => a.Name.StartsWith("m-", StringComparison.Ordinal))
            .OrderByDescending(a => a.CreatedAt, StringComparer.Ordinal).FirstOrDefault();
        string[] previous = Array.Empty<string>();
        var keep = new HashSet<string>(StringComparer.Ordinal);
        if (manifestAsset is not null)
        {
            keep.Add(manifestAsset.Name);
            using var old = JsonDocument.Parse(await api.DownloadAssetAsync(manifestAsset.Id, ct));
            previous = old.RootElement.EnumerateArray().Select(x => x.GetString() ?? "").ToArray();
            foreach (string hash in previous) keep.Add("b-" + hash + ".zip");
        }

        var groups = GetBuckets();
        var hashes = new string[BucketCount];
        var cache = ReadHashCache();
        var nextCache = new Dictionary<string, HashEntry>(StringComparer.Ordinal);
        for (int i = 0; i < BucketCount; i++)
        {
            string fingerprint = Fingerprint(groups[i]);
            string key = i.ToString(CultureInfo.InvariantCulture);
            if (cache.TryGetValue(key, out var entry) && entry.Fingerprint == fingerprint) hashes[i] = entry.Hash;
            else hashes[i] = await HashBucketAsync(groups[i], ct);
            nextCache[key] = new HashEntry(fingerprint, hashes[i]);
            status($"Checking server changes ({i + 1}/{BucketCount})...");
        }
        if (previous.SequenceEqual(hashes, StringComparer.Ordinal))
        {
            foreach (var asset in assets)
                if (!keep.Contains(asset.Name)) await api.DeleteAssetAsync(asset.Id, ct);
            SaveLocalHashes(hashes);
            SaveHashCache(nextCache);
            status("No server changes to upload.");
            return;
        }

        var currentAssets = assets.ToDictionary(a => a.Name, StringComparer.Ordinal);
        var keep = new HashSet<string>(StringComparer.Ordinal);
        int changedCount = 0;
        for (int i = 0; i < BucketCount; i++)
        {
            string hash = hashes[i];
            string name = "b-" + hash + ".zip";
            keep.Add(name);
            if (previous.Length > i && previous[i] == hash) continue;
            string localArchive = Path.Combine(stateDir, $"bucket-{i}.zip");
            if (groups[i].Count == 0)
            {
                File.Delete(localArchive);
                continue;
            }
            if (!currentAssets.ContainsKey(name))
            {
                status($"Uploading changed server files ({++changedCount})...");
                await CreateBucketAsync(groups[i], localArchive, ct);
                await api.UploadAssetAsync(releaseId, name, localArchive, ct);
            }
            else if (!File.Exists(localArchive))
            {
                await CreateBucketAsync(groups[i], localArchive, ct);
            }
        }

        string manifestName = "m-" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() + ".json";
        string manifestPath = Path.Combine(stateDir, "manifest-upload.json");
        await File.WriteAllTextAsync(manifestPath, JsonSerializer.Serialize(hashes), ct);
        await api.UploadAssetAsync(releaseId, manifestName, manifestPath, ct);
        keep.Add(manifestName);
        foreach (var asset in assets)
            if (!keep.Contains(asset.Name)) await api.DeleteAssetAsync(asset.Id, ct);
        SaveLocalHashes(hashes);
        SaveHashCache(nextCache);
        status("Server changes uploaded.");
    }

    private List<List<string>> GetBuckets()
    {
        var groups = Enumerable.Range(0, BucketCount).Select(_ => new List<string>()).ToArray();
        string metadata = Path.Combine(serverDir, "craftshare-server.json");
        bool paper = false;
        if (File.Exists(metadata))
        {
            try
            {
                using var doc = JsonDocument.Parse(File.ReadAllText(metadata));
                string loader = JsonUtil.String(doc.RootElement, "loader");
                paper = loader is "paper" or "purpur";
            }
            catch { }
        }
        foreach (string file in Directory.EnumerateFiles(serverDir, "*", SearchOption.AllDirectories))
        {
            string name = Path.GetRelativePath(serverDir, file).Replace('\\', '/');
            if (name.StartsWith("logs/", StringComparison.Ordinal) || name.EndsWith("session.lock", StringComparison.Ordinal)) continue;
            if (paper && (name.StartsWith("cache/", StringComparison.Ordinal) || name.StartsWith("libraries/", StringComparison.Ordinal)
                || name.StartsWith("versions/", StringComparison.Ordinal) || name.StartsWith("plugins/.paper-remapped/", StringComparison.Ordinal))) continue;
            groups[JavaBucket(name)].Add(file);
        }
        foreach (var group in groups) group.Sort((a, b) => string.CompareOrdinal(Relative(a), Relative(b)));
        return groups.ToList();
    }

    private int JavaBucket(string name)
    {
        int hash = 0;
        unchecked { foreach (char c in name) hash = hash * 31 + c; }
        return ((hash % BucketCount) + BucketCount) % BucketCount;
    }

    private string Relative(string path) => Path.GetRelativePath(serverDir, path).Replace('\\', '/');

    private async Task<string> HashBucketAsync(List<string> files, CancellationToken ct)
    {
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        byte[] buffer = new byte[65536];
        foreach (string file in files)
        {
            long size = new FileInfo(file).Length;
            byte[] header = Encoding.UTF8.GetBytes(Relative(file) + "\0" + size.ToString(CultureInfo.InvariantCulture) + "\0");
            hash.AppendData(header);
            await using var stream = File.OpenRead(file);
            int read;
            while ((read = await stream.ReadAsync(buffer, ct)) > 0) hash.AppendData(buffer, 0, read);
        }
        return Convert.ToHexString(hash.GetHashAndReset()).ToLowerInvariant();
    }

    private string Fingerprint(List<string> files)
    {
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        foreach (string file in files)
        {
            var info = new FileInfo(file);
            string modifiedNanos = (info.LastWriteTimeUtc.Ticks * 100L).ToString(CultureInfo.InvariantCulture);
            byte[] header = Encoding.UTF8.GetBytes(Relative(file) + "\0" + info.Length.ToString(CultureInfo.InvariantCulture) + "\0" + modifiedNanos + "\0");
            hash.AppendData(header);
        }
        return Convert.ToHexString(hash.GetHashAndReset()).ToLowerInvariant();
    }

    private Dictionary<string, HashEntry> ReadHashCache()
    {
        string path = Path.Combine(stateDir, "hash-cache.json");
        try
        {
            using var doc = JsonDocument.Parse(File.ReadAllText(path));
            var result = new Dictionary<string, HashEntry>(StringComparer.Ordinal);
            foreach (var prop in doc.RootElement.EnumerateObject())
                result[prop.Name] = new HashEntry(JsonUtil.String(prop.Value, "fingerprint"), JsonUtil.String(prop.Value, "hash"));
            return result;
        }
        catch { return new Dictionary<string, HashEntry>(StringComparer.Ordinal); }
    }

    private void SaveHashCache(Dictionary<string, HashEntry> cache) =>
        File.WriteAllText(Path.Combine(stateDir, "hash-cache.json"), JsonSerializer.Serialize(cache, new JsonSerializerOptions { PropertyNamingPolicy = JsonNamingPolicy.CamelCase }));

    private async Task CreateBucketAsync(List<string> files, string archivePath, CancellationToken ct)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(archivePath)!);
        await using var output = File.Create(archivePath);
        using var zip = new ZipArchive(output, ZipArchiveMode.Create, leaveOpen: true);
        foreach (string file in files)
        {
            ct.ThrowIfCancellationRequested();
            var entry = zip.CreateEntry(Relative(file), CompressionLevel.Optimal);
            await using var entryStream = entry.Open();
            await using var source = File.OpenRead(file);
            await source.CopyToAsync(entryStream, 1024 * 1024, ct);
        }
    }

    private void RemoveArchiveFiles(string archivePath)
    {
        using var archive = ZipFile.OpenRead(archivePath);
        foreach (var entry in archive.Entries)
        {
            string path = SafePath(entry.FullName);
            if (File.Exists(path)) File.Delete(path);
        }
    }

    private void Extract(Stream input, string destination)
    {
        using var archive = new ZipArchive(input, ZipArchiveMode.Read, leaveOpen: true);
        foreach (var entry in archive.Entries)
        {
            if (entry.FullName.EndsWith('/')) continue;
            string path = SafePath(entry.FullName);
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            using var source = entry.Open();
            using var target = File.Create(path);
            source.CopyTo(target);
        }
    }

    private string SafePath(string relative)
    {
        string clean = relative.Replace('/', Path.DirectorySeparatorChar).Replace('\\', Path.DirectorySeparatorChar);
        string path = Path.GetFullPath(Path.Combine(serverDir, clean));
        string prefix = Path.GetFullPath(serverDir) + Path.DirectorySeparatorChar;
        if (!path.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) throw new InvalidDataException("Unsafe path in server archive.");
        return path;
    }

    private string[] ReadLocalHashes()
    {
        string path = Path.Combine(stateDir, "manifest.json");
        try { return JsonSerializer.Deserialize<string[]>(File.ReadAllText(path)) ?? Array.Empty<string>(); }
        catch { return Array.Empty<string>(); }
    }

    private void SaveLocalHashes(string[] hashes) =>
        File.WriteAllText(Path.Combine(stateDir, "manifest.json"), JsonSerializer.Serialize(hashes));

    private void ClearServerDirectory()
    {
        if (!Directory.Exists(serverDir)) return;
        foreach (string file in Directory.EnumerateFiles(serverDir, "*", SearchOption.AllDirectories)) File.Delete(file);
        foreach (string directory in Directory.EnumerateDirectories(serverDir, "*", SearchOption.AllDirectories)
                     .OrderByDescending(x => x.Length)) Directory.Delete(directory, recursive: false);
    }

    private static List<RemoteAsset> ReadAssets(JsonElement release)
    {
        var result = new List<RemoteAsset>();
        if (!release.TryGetProperty("assets", out var assets) || assets.ValueKind != JsonValueKind.Array) return result;
        foreach (var asset in assets.EnumerateArray())
            result.Add(new RemoteAsset(JsonUtil.ValueText(asset, "id"), JsonUtil.String(asset, "name"), JsonUtil.String(asset, "created_at")));
        return result;
    }

    private sealed record RemoteAsset(string Id, string Name, string CreatedAt);
    private sealed record HashEntry(string Fingerprint, string Hash);
}
