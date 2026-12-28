using System.Reflection;

namespace CraftShare.Windows;

internal static class BuildInfo
{
    public static string MinecraftVersion { get; } =
        typeof(BuildInfo).Assembly.GetCustomAttributes<AssemblyMetadataAttribute>()
            .FirstOrDefault(x => x.Key == "MinecraftBuildVersion")?.Value ?? "all";
}
