# CraftShare Windows host

This is the Windows desktop host for CraftShare servers. It signs in with a group-issued app account, fetches a shared server, starts its Purpur or Paper server process, publishes a host lock, and saves only changed server buckets when the host stops. GitHub Actions publishes separate self-contained Windows x64 apps for Minecraft 1.21.1, 1.21.4, 1.21.8, and 26.4.1, each with its matching Java runtime included. Download the app matching the Minecraft version in the shared server settings.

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

The default role is `host`. If this Windows account should also be able to change owner-only server options such as Bedrock crossplay, issue it with `role = "owner"` in the request body. Only give that role to a trusted owner.

The response contains the username's one-time app ID and UUID. The app ID is bound to that username at issuance; users enter only their username and password in the app. The password is stored as a salted PBKDF2 hash and the app ID as a SHA-256 hash. App accounts only receive access to the server tag supplied during issuance.

## Start hosting

Open `CraftShare.exe`, enter the group's Worker URL and issued username/password, then sign in. Select the shared server and click **Load server**. An owner account can then change **Enable Bedrock crossplay (Geyser + Floodgate)**; the app saves that setting into the shared server. Enter the Playit Java tunnel address, accept the Minecraft EULA, and click **Start hosting**. The app downloads and launches the official signed Playit agent automatically. The first Playit run still needs its one-time claim prompt and tunnel setup. Bedrock also needs a Playit Bedrock (NetherNet) tunnel configured once by the group owner in Geyser.

The first fetch downloads the current server snapshot. Later fetches download only changed buckets. On stop, unchanged buckets are reused and only changed buckets plus a small manifest are uploaded.

## Build locally

```powershell
dotnet publish CraftShare.Windows/CraftShare.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -o publish
```

The GitHub workflow also copies Java 25 into the published artifact so users don't need a separate Java install.
