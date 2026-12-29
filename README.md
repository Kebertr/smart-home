# Two-lamp API

Java 21 serves HTTP. A Python TinyTuya adapter talks directly to each bulb over Wi-Fi.
This assumes Tuya-compatible Deltaco RGB bulbs with data points 20 (power),
21 (mode), 22 (white brightness) and 24 (12-digit HSV color). Check your model
before setup. Matter-only or Zigbee lamps require a different adapter.

## Setup

1. Pair the lamps and reserve their IP addresses in the router. The Docker host must reach both lamps.
2. On a fresh checkout run `cp .env.example .env` if .env is absent.
3. For each lamp fill in its device ID, LAN IP, local key and protocol version in .env.
   The key is a per-device secret, separate from your Wi-Fi password. Keep the single
   quotes around keys. The version defaults to 3.3 and must match the bulb.
   The [TinyTuya setup guide](https://github.com/jasonacox/tinytuya#setup) covers
   the device scan and local key wizard for accounts linked to a Tuya developer project.
   If your app cannot link, check model compatibility with Smart Life before re-pairing.
   Re-pairing can change local keys.
4. Run `docker compose up -d --build`. After editing .env run `docker compose up -d`
   to recreate the service. Stop with `docker compose down`.

## Server settings

- `BIND_IP=127.0.0.1` publishes Docker's port only on the local machine. To accept
  LAN requests, use the server's LAN IP, e.g. `192.168.1.50`.
- `API_URL=http://localhost` is the client URL without a port or trailing slash.
  On the LAN use e.g. `http://192.168.1.50` or a hostname that resolves to it.
- `PORT=8080` sets the Java listener and Docker port. Compose binds Java to all
  interfaces inside the container so Docker can forward requests.

Run `docker compose up -d` after changing settings. The API has no authentication.
Restrict access to trusted clients and avoid publishing it directly to the internet.
Keep .env private. It is ignored by Git and excluded from the Docker build.

## Examples

Replace the lamp number with 1 or 2. PUT requests take no body.

```sh
API_URL=$(grep '^API_URL=' .env | cut -d= -f2-)
PORT=$(grep '^PORT=' .env | cut -d= -f2)
BASE="$API_URL:$PORT"
curl "$BASE/health"
curl -X PUT "$BASE"/lamps/1/power/on
curl -X PUT "$BASE"/lamps/1/rgb/255/80/0
curl -X PUT "$BASE"/lamps/1/brightness/40
curl -X PUT "$BASE"/lamps/1/saturation/75
curl -X PUT "$BASE"/lamps/2/power/off
```

RGB channels range from 0 to 255. RGB sets brightness from the highest channel.
Set brightness afterward to dim the selected color. Brightness and saturation
range from 0 to 100. Zero brightness or black turns the lamp off. Saturation
controls color intensity in color mode. Positive brightness outside color mode
selects white. Color and brightness commands turn the lamp on unless set to black or zero.

Health reports HTTP availability only. A successful PUT means the adapter sent
the command. There is no physical state verification. HTTP 503 indicates missing
configuration, 409 requires RGB mode, and 502 or 504 indicates a device or adapter problem.



## Control panel

Open the configured API URL and port in your browser (default http://localhost:8080/).
Choose Lamp 1 or Lamp 2. The panel reads `GET /lamps/1/status` or
`GET /lamps/2/status` on selection, after each command and on refresh.
Drag on the color board or tap the swatch for a native picker. The board keeps
the current brightness. Moving the slider to zero turns the lamp off.

### React development

Docker builds the React panel with pnpm and serves the bundled page through Java.
After editing frontend files run `docker compose up -d --build`.
For a local frontend build, use Node 24 and pnpm:

```sh
pnpm --dir frontend install --frozen-lockfile
pnpm --dir frontend run build
```

The generated index.html is ignored by Git. The browser uses same-origin API paths.

## Java API tests

Run `./test-java.sh` from the repository root with Docker running. The first
build downloads JUnit 5. The script runs the suite on every invocation, even
when Docker reuses the image. A failing test returns a nonzero exit code.

`LampsTest.java` starts the Java HTTP handler on a temporary loopback port
with fake settings and a simulated device adapter. The test container runs
with external networking disabled and does not load .env. The suite covers
health, status, command routing, input validation, HTTP methods, missing
configuration and device errors. The production image excludes JUnit.

## GitHub Actions and GHCR

The single workflow in `.github/workflows/ci.yml` runs JUnit and the React
build in parallel on pull requests and pushes to main. It then builds one
Linux amd64 image and tests the bundled page, Java API and Python adapter
with fake lamps. Only pushes to main publish that tested image. The workflow
does not deploy to your server.

1. Create an empty GitHub repository and enable GitHub Actions. The workflow
   uses the built-in GITHUB_TOKEN with package write permission. No registry
   secret or lamp credentials are needed in GitHub. If a package already exists
   under the same name, grant this repository write access in its package settings.
2. For a new local repository without a remote, replace OWNER and REPO below.
   Review the staged files before committing. Keep .env out of Git.

```sh
git remote add origin https://github.com/OWNER/REPO.git
git add .
git diff --cached --name-only
git commit -m "Add smart home app and GHCR workflow"
git push -u origin main
```

3. Check the Actions run summary for the lowercase image name. Each successful
   main build publishes `ghcr.io/owner/repo:latest` and a tag such as
   `ghcr.io/owner/repo:sha-0123456789ab`. To require passing checks before
   merge, enable a branch ruleset for main and select all three jobs.

### Run the published image on a server

Use a Linux amd64 host with Docker Engine, Compose v2 or newer and network
access to both lamps. Open the successful main run in GitHub Actions and
download the **smart-home-deployment** artifact. Extract it into a dedicated
server directory. The workflow generates a server version of `compose.yaml`
using the repository's GHCR image tagged `latest` and includes `.env.example`.
The source checkout's Compose file remains for local builds.

In the extracted directory, copy `.env.example` to `.env` once and fill in the
lamp settings as described in Setup. Keep this file when updating.

For a private package, sign in once with a GitHub account that can read it.
Enter a [personal access token (classic) with read:packages](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)
at the password prompt. Skip login for a public image.

```sh
docker login ghcr.io -u YOUR_GITHUB_USERNAME
```

Run these commands for the first deployment and each update:

```sh
docker compose pull
docker compose up -d
docker compose ps
curl -fsS http://127.0.0.1:8080/health
```

Adjust the health URL if you changed the bind address or port. For rollback,
add `LAMP_IMAGE=ghcr.io/owner/repo:sha-0123456789ab` to .env using your previous image tag and repeat the commands. Keep the
default loopback binding when using a reverse proxy on the same host.
The server does not need the source tree, Java, Python or pnpm installed.

### Reproduce CI locally

From the repository root with Docker running:

```sh
./test-java.sh
docker build --target ui .
docker build -t smart-home:ci .
docker run --rm -i --network none --entrypoint python3 smart-home:ci - < test_lamps.py
```
