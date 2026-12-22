# Run Project Pilot locally

[Home](README.md) · [First review](USAGE.md)

## 1. Download the release

Install Git, Docker Desktop or Docker Engine with Compose v2, and desktop VS Code. Start Docker. Use Linux containers on Windows.

```sh
git clone https://github.com/code-with-zoro/Project_Pilot.git
cd Project_Pilot
docker pull garvsingh2703/project_pilot:vf-0-1
```

## 2. Create private settings

For a **new installation only**, copy `.env.example` to `.env` in the project root. Keep an existing installation's settings and volumes together. Never commit or share this file.

| Setting | Value |
|---|---|
| PILOT_PORT | An unused port, for example 8123 |
| DB_USER | pilot |
| WEBHOOK_PATH | /intake/ followed by the output of `openssl rand -hex 16` |
| DB_PASSWORD, BROKER_PASSWORD, JWT_SECRET, PROVIDER_ENCRYPTION_KEY | Run `openssl rand -base64 32` four times and paste a different result into each field |
| CORS_ORIGIN | Leave blank for the bundled UI |
| DOCUMENTATION_HOSTS | Leave blank to disable website imports or list approved documentation hosts |

If OpenSSL is unavailable, run this in PowerShell four times for the four secrets. Use a fresh `[guid]::NewGuid().ToString("N")` after /intake/ for the webhook.

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

## 3. Start and verify

```sh
docker compose -f compose.release.yaml up -d --wait
docker compose -f compose.release.yaml ps
```

Wait for **healthy**. Open [the workbench](http://localhost:8123) and [health endpoint](http://localhost:8123/actuator/health) using your chosen port. Expect UP. The Compose file supplies the rabbitmq loopback alias, persistent volumes and localhost binding. A bare docker run omits these settings.

If startup fails, inspect `docker compose -f compose.release.yaml logs --tail 80 pilot` locally. Check the port and keys. Avoid sharing unredacted logs.

## 4. Download the VS Code companion

Open [Ppilot-vf1 on Marketplace](https://marketplace.visualstudio.com/items?itemName=Garv-Singh-2704.ppilot-vf1) or search Extensions for `@id:Garv-Singh-2704.ppilot-vf1`. Check the publisher and version before installing. [Extension source](https://github.com/code-with-zoro/ProjectPilot_extenion).

The audited V2 build is a separate release candidate. Marketplace versions may differ. If you have the V2 package, open Extensions → … → Install from VSIX and select `ppilot-vf1-2.0.0.vsix`. Reload when prompted. V2 privacy controls require V2.

Continue to [pairing and your first review](USAGE.md).

## Stop and restart

Run `docker compose -f compose.release.yaml down` to stop. Repeat the startup command to resume. Avoid `down -v` because it deletes stored data. Back up the volumes and private settings before upgrades.
