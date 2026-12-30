using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;

namespace CraftShare.Windows;

internal sealed class CraftShareClient : IDisposable
{
    private readonly HttpClient http = new(new HttpClientHandler { AllowAutoRedirect = true }) { Timeout = TimeSpan.FromMinutes(15) };
    private Uri service = new("https://localhost");
    public string Token { get; private set; } = "";
    public string UserId { get; private set; } = "";
    public string Username { get; private set; } = "";
    public string ServerRole { get; private set; } = "";
    public string GroupKey { get; private set; } = "";
    public string ServerTag { get; private set; } = "state";
    public bool SignedIn => Token.Length > 0;

    public void SetServer(string tag)
    {
        if (!System.Text.RegularExpressions.Regex.IsMatch(tag, "^state(-[0-9]+)?$")) throw new InvalidDataException("Unsupported CraftShare server tag.");
        ServerTag = tag;
    }

    public async Task LoginAsync(string groupUrl, string username, string password, CancellationToken ct)
    {
        if (!Uri.TryCreate(groupUrl.Trim().TrimEnd('/'), UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps)
            throw new InvalidDataException("Enter the HTTPS URL of your CraftShare Worker.");
        service = uri;
        GroupKey = Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(Encoding.UTF8.GetBytes(uri.Host.ToLowerInvariant())))[..16].ToLowerInvariant();
        using var req = new HttpRequestMessage(HttpMethod.Post, new Uri(service, "/app/login"));
        req.Content = JsonContent(new { username, password });
        using var response = await http.SendAsync(req, ct);
        using var doc = await ReadJsonAsync(response, ct);
        Token = NeedString(doc.RootElement, "token");
        UserId = NeedString(doc.RootElement, "uuid");
        Username = NeedString(doc.RootElement, "name");
    }

    public async Task<List<ServerRelease>> ListServersAsync(CancellationToken ct)
    {
        using var doc = await GetJsonAsync("/gh/releases", ct);
        var result = new List<ServerRelease>();
        foreach (var item in doc.RootElement.EnumerateArray())
        {
            string tag = JsonUtil.String(item, "tag_name");
            if (!System.Text.RegularExpressions.Regex.IsMatch(tag, "^state(-[0-9]+)?$")) continue;
            result.Add(new ServerRelease(JsonUtil.ValueText(item, "id"), JsonUtil.String(item, "name", "Minecraft Server"), tag,
                JsonUtil.String(item, "created_at"), item.GetProperty("assets").Clone()));
        }
        return result;
    }

    public async Task<JsonDocument> GetReleaseAsync(string tag, CancellationToken ct) =>
        await GetJsonAsync("/gh/releases/tags/" + Uri.EscapeDataString(tag), ct);

    public async Task<string> GetRoleAsync(string tag, CancellationToken ct)
    {
        using var doc = await GetJsonAsync("/role?server=" + Uri.EscapeDataString(tag), ct);
        ServerRole = NeedString(doc.RootElement, "role");
        return ServerRole;
    }

    public async Task<byte[]> DownloadAssetAsync(string assetId, CancellationToken ct)
    {
        using var req = Request(HttpMethod.Get, "/gh/releases/assets/" + Uri.EscapeDataString(assetId));
        req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/octet-stream"));
        using var response = await http.SendAsync(req, HttpCompletionOption.ResponseHeadersRead, ct);
        await EnsureOk(response, ct);
        return await response.Content.ReadAsByteArrayAsync(ct);
    }

    public async Task DownloadAssetToFileAsync(string assetId, string path, CancellationToken ct)
    {
        using var req = Request(HttpMethod.Get, "/gh/releases/assets/" + Uri.EscapeDataString(assetId));
        req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/octet-stream"));
        using var response = await http.SendAsync(req, HttpCompletionOption.ResponseHeadersRead, ct);
        await EnsureOk(response, ct);
        await using var input = await response.Content.ReadAsStreamAsync(ct);
        await using var output = new FileStream(path, FileMode.Create, FileAccess.Write, FileShare.None, 1024 * 1024, useAsync: true);
        await input.CopyToAsync(output, 1024 * 1024, ct);
    }

    public async Task UploadAssetAsync(string releaseId, string name, string filePath, CancellationToken ct)
    {
        using var req = Request(HttpMethod.Post, "/gh-upload/releases/" + Uri.EscapeDataString(releaseId) + "/assets?name=" + Uri.EscapeDataString(name));
        req.Content = new StreamContent(File.OpenRead(filePath), 1024 * 1024);
        req.Content.Headers.ContentType = new MediaTypeHeaderValue("application/octet-stream");
        using var response = await http.SendAsync(req, HttpCompletionOption.ResponseHeadersRead, ct);
        await EnsureOk(response, ct);
    }

    public async Task DeleteAssetAsync(string assetId, CancellationToken ct)
    {
        using var req = Request(HttpMethod.Delete, "/gh/releases/assets/" + Uri.EscapeDataString(assetId));
        using var response = await http.SendAsync(req, ct);
        await EnsureOk(response, ct);
    }

    public async Task<JsonDocument?> GetLockAsync(CancellationToken ct)
    {
        using var req = Request(HttpMethod.Get, "/gh/contents/lock" + Suffix() + ".json");
        using var response = await http.SendAsync(req, ct);
        if (response.StatusCode == HttpStatusCode.NotFound) return null;
        return await ReadJsonAsync(response, ct);
    }

    public Task<string> AcquireHostLockAsync(string address, CancellationToken ct) => PutLockAsync(address, false, false, ct, ensureFree: true);

    public async Task<string> PutLockAsync(string address, bool closing, bool stopped, CancellationToken ct, bool ensureFree = false)
    {
        using var old = await GetLockAsync(ct);
        string? sha = old is not null && old.RootElement.TryGetProperty("sha", out var s) ? s.GetString() : null;
        if (ensureFree && old is not null && old.RootElement.TryGetProperty("content", out var content))
        {
            try
            {
                using var lockDoc = JsonDocument.Parse(Convert.FromBase64String(content.GetString() ?? ""));
                long at = lockDoc.RootElement.TryGetProperty("time", out var time) ? time.GetInt64() : 0;
                bool isClosing = lockDoc.RootElement.TryGetProperty("closing", out var c) && c.ValueKind == JsonValueKind.True;
                if (at > DateTimeOffset.UtcNow.ToUnixTimeSeconds() - 180 && !isClosing)
                    throw new InvalidOperationException("Someone is already hosting this CraftShare server.");
            }
            catch (FormatException) { }
            catch (JsonException) { }
        }
        var lockData = JsonSerializer.SerializeToUtf8Bytes(new { address, closing, time = DateTimeOffset.UtcNow.ToUnixTimeSeconds(), stopped, hostId = UserId });
        var body = new Dictionary<string, object?>
        {
            ["message"] = "lock",
            ["content"] = Convert.ToBase64String(lockData)
        };
        if (!string.IsNullOrEmpty(sha)) body["sha"] = sha;
        using var req = Request(HttpMethod.Put, "/gh/contents/lock" + Suffix() + ".json");
        req.Content = JsonContent(body);
        using var response = await http.SendAsync(req, ct);
        using var doc = await ReadJsonAsync(response, ct);
        return NeedString(doc.RootElement.GetProperty("content"), "sha");
    }

    public async Task CheckHostFreeAsync(CancellationToken ct)
    {
        using var old = await GetLockAsync(ct);
        if (old is null || !old.RootElement.TryGetProperty("content", out var content)) return;
        try
        {
            using var lockDoc = JsonDocument.Parse(Convert.FromBase64String(content.GetString() ?? ""));
            long at = lockDoc.RootElement.TryGetProperty("time", out var time) ? time.GetInt64() : 0;
            bool closing = lockDoc.RootElement.TryGetProperty("closing", out var c) && c.ValueKind == JsonValueKind.True;
            if (at > DateTimeOffset.UtcNow.ToUnixTimeSeconds() - 180 && !closing)
                throw new InvalidOperationException("Someone is already hosting this CraftShare server.");
        }
        catch (FormatException) { }
        catch (JsonException) { }
    }

    public async Task DeleteLockAsync(string sha, CancellationToken ct)
    {
        using var current = await GetLockAsync(ct);
        if (current is null || !current.RootElement.TryGetProperty("content", out var content)) return;
        try
        {
            using var lockDoc = JsonDocument.Parse(Convert.FromBase64String(content.GetString() ?? ""));
            if (!lockDoc.RootElement.TryGetProperty("hostId", out var hostId) || hostId.GetString() != UserId) return;
            if (current.RootElement.TryGetProperty("sha", out var currentSha) && currentSha.GetString() is { Length: > 0 } actualSha)
                sha = actualSha;
        }
        catch (FormatException) { return; }
        catch (JsonException) { return; }
        using var req = Request(HttpMethod.Delete, "/gh/contents/lock" + Suffix() + ".json");
        req.Content = JsonContent(new { message = "unlock", sha });
        using var response = await http.SendAsync(req, ct);
        await EnsureOk(response, ct);
    }

    private string Suffix() => ServerTag == "state" ? "" : "-" + ServerTag;

    private HttpRequestMessage Request(HttpMethod method, string path)
    {
        var req = new HttpRequestMessage(method, new Uri(service, path));
        req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", Token);
        req.Headers.TryAddWithoutValidation("X-Server", ServerTag);
        req.Headers.UserAgent.ParseAdd("CraftShare-Windows/1.0");
        return req;
    }

    private async Task<JsonDocument> GetJsonAsync(string path, CancellationToken ct)
    {
        using var req = Request(HttpMethod.Get, path);
        using var response = await http.SendAsync(req, ct);
        return await ReadJsonAsync(response, ct);
    }

    private static StringContent JsonContent(object value) =>
        new(JsonSerializer.Serialize(value), Encoding.UTF8, "application/json");

    private static async Task<JsonDocument> ReadJsonAsync(HttpResponseMessage response, CancellationToken ct)
    {
        string text = await response.Content.ReadAsStringAsync(ct);
        if (!response.IsSuccessStatusCode)
        {
            string message = "HTTP " + (int)response.StatusCode;
            try { message = JsonDocument.Parse(text).RootElement.GetProperty("error").GetString() ?? message; } catch { }
            throw new HttpRequestException(message, null, response.StatusCode);
        }
        return JsonDocument.Parse(text);
    }

    private static async Task EnsureOk(HttpResponseMessage response, CancellationToken ct)
    {
        if (response.IsSuccessStatusCode) return;
        using var doc = await ReadJsonAsync(response, ct);
    }

    private static string NeedString(JsonElement element, string name) =>
        element.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.String && !string.IsNullOrEmpty(value.GetString())
            ? value.GetString()! : throw new InvalidDataException("The CraftShare Worker response is missing " + name + ".");

    public void Dispose() { http.Dispose(); }
}
