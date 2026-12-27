using System.Text.Json;

namespace CraftShare.Windows;

internal sealed record ServerRelease(string Id, string Name, string Tag, string CreatedAt, JsonElement Assets);
internal sealed record ServerSettings(string Loader, string Version, int Ram, bool Bedrock);

internal static class JsonUtil
{
    public static string ValueText(JsonElement value, string key, string fallback = "") =>
        value.TryGetProperty(key, out var p) && p.ValueKind is JsonValueKind.String or JsonValueKind.Number ? p.ToString() : fallback;

    public static string String(JsonElement value, string key, string fallback = "") =>
        value.TryGetProperty(key, out var p) && p.ValueKind == JsonValueKind.String ? p.GetString() ?? fallback : fallback;

    public static int Int(JsonElement value, string key, int fallback) =>
        value.TryGetProperty(key, out var p) && p.TryGetInt32(out var n) ? n : fallback;

    public static bool Bool(JsonElement value, string key) =>
        value.TryGetProperty(key, out var p) && p.ValueKind == JsonValueKind.True;
}
