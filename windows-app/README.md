# CraftShare Windows host

This is the Windows desktop host for CraftShare servers. It signs in with a group-issued app account, fetches a shared server, starts its Purpur or Paper server process, publishes a host lock, and saves only changed server buckets when the host stops. The GitHub Actions workflow publishes a self-contained Windows x64 app with Java 25 included.

## Issue an app account

From the `worker` directory, add a long random Cloudflare secret named `APP_ADMIN_KEY` and deploy the Worker:

```powershell
wrangler secret put APP_ADMIN_KEY
wrangler deploy
```

In the PowerShell session you use to issue accounts, set `CRAFTSHARE_APP_ADMIN_KEY` to the same value entered for the Worker secret. Keep this owner key private.

Use the same value only from an owner machine to issue each account. Supply a server tag such as `state` to grant that account host access to the shared server:

```powershell
$body = @{ username = "BedrockHost"; password = "use-a-long-password"; server = "state" } | ConvertTo-Json
Invoke-RestMethod -Method Post `
  -Uri "https://YOUR-WORKER.workers.dev/app/accounts" `
  -Headers @{ "X-App-Admin" = $env:CRAFTSHARE_APP_ADMIN_KEY } `
  -ContentType "application/json" `
  -Body $body
```

The response contains the username's one-time app ID and UUID. Give the app ID and password to that user through a private channel. The password is stored as a salted PBKDF2 hash; the app ID is stored as a SHA-256 hash. App accounts only receive access to the server tag supplied during issuance.

## Start hosting

Open `CraftShare.exe`, enter the group's Worker URL and the issued app credentials, then sign in. Select the shared server, enter its Playit Java tunnel address, accept the Minecraft EULA, and start hosting. Keep the Playit agent running while the server is online. Bedrock also needs a Playit Bedrock (NetherNet) tunnel configured once by the group owner in Geyser.

The first fetch downloads the current server snapshot. Later fetches download only changed buckets. On stop, unchanged buckets are reused and only changed buckets plus a small manifest are uploaded.

## Build locally

```powershell
dotnet publish CraftShare.Windows/CraftShare.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -o publish
```

The GitHub workflow also copies Java 25 into the published artifact so users don't need a separate Java install.
