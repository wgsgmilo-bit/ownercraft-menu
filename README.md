# OwnerCraft Menu

An owner-only Minecraft cheat menu for Android, built with a GitHub Actions release pipeline.

The app opens a cheat menu only when a Paper server (or a world you host on Paper) runs the included OwnerCraft plugin and gives it the same owner key. Every action is checked on the server. A public server has no matching plugin or key, so the app shows:

> **You cannot use it here.**

This is not a modified Minecraft client and it is not a public-server hack client. It cannot inject code into Minecraft or change a server that does not run your plugin.

## Download

Get the latest files from [GitHub Releases](https://github.com/wgsgmilo-bit/ownercraft-menu/releases/latest):

- `OwnerCraftMenu.apk` - the Android menu (Android 8.0 or newer).
- `OwnerCraftMenu-Plugin.jar` - the Paper plugin that proves ownership and runs each action.

## How the lock works

1. The server owner installs the plugin and gets a random 32-character owner key from the plugin config, or runs `/ownercraft key` in the server console.
2. The Android app sends the address and key to the plugin. The plugin compares the key, and only then returns the server name and player list.
3. If the key is missing or wrong, the plugin answers with HTTP 403 and `You cannot use it here.`. The app locks and hides the menu.
4. If a public server answers with a normal web page, refuses the connection, or does not confirm ownership, the app also shows **You cannot use it here.**
5. Every menu action repeats the owner-key check on the server. If the key is changed or the plugin stops, the menu locks again. A modified APK still cannot run an action without the server-side key.

The owner key is never saved by the app. The app saves only the last address so you do not have to type it again.

## Install the plugin (Paper 1.20.4, Java 17+)

Paper 1.20.4 is the tested version. Other 1.20.x versions may work, but are not tested.

1. Download `OwnerCraftMenu-Plugin.jar` from Releases.
2. Put it in your server's `plugins/` folder and start the server once.
3. Open `plugins/OwnerCraftMenu/config.yml`. Set `display-name` to the name you want in the app. Leave `owner-key` blank to keep the generated key, or set your own key (at least 16 characters). Restart the server after edits.
4. Get the key from `plugins/OwnerCraftMenu/config.yml`, or run this in the server console:
   ```text
   ownercraft key
   ```
5. Check the console for a line like `Owner menu API started on 0.0.0.0:8765`.
6. Make TCP port `8765` reachable only from your phone or your private network. Do not open this port to the public internet. The plugin serves plain HTTP. For remote use, put it behind an HTTPS reverse proxy on a private network or VPN, and enter the `https://` address in the app.

Useful console commands:

| Command | What it does |
| --- | --- |
| `ownercraft key` | Shows the owner key. Keep it secret. |
| `ownercraft status` | Shows the listen address, port, display name, and online player count. |

Plugin settings in `plugins/OwnerCraftMenu/config.yml`:

```yaml
display-name: "My World"
bind-address: "0.0.0.0"
port: 8765
owner-key: ""
```

## Install the app

1. Copy `OwnerCraftMenu.apk` to your Android phone and allow installs from your file manager or browser when asked.
2. Open **OwnerCraft Menu**.
3. Enter the address and owner key:
   - Same Wi-Fi: `192.168.1.50:8765`
   - Hostname: `play.example.com` (adds port `8765`)
   - HTTPS proxy: `https://menu.example.com` (uses port `443` unless you add a port)
4. Tap **CHECK ACCESS**.
5. Join the server in Minecraft with your account. In the app, pick your player name and tap **REFRESH** if needed.

If the check fails, the app shows **You cannot use it here.** and the reason. Fix the address or key, then tap **TRY ANOTHER SERVER OR WORLD**.

## Using it on your own world

The ownership proof lives in the plugin, so a normal single-player or "Open to LAN" world cannot load it. To use the menu on your own world, start or copy that world on a Paper server that you control, install the plugin there, and join from Minecraft. That Paper server hosts your world and holds your owner key. Public servers and normal LAN worlds cannot pass the check.

## Menu actions

Pick a target player. The server runs each action on that player and returns a result message.

| Section | Action | Effect |
| --- | --- | --- |
| Movement | Fly | Turns flight on or off for the target player. |
| Movement | Speed boost | Cycles x1 to x5 walk and fly speed. |
| Movement | Jump Boost II | Jump Boost II for 30 minutes. |
| Powers | Night Vision | Night Vision for 30 minutes. |
| Powers | Haste III | Haste III for 30 minutes. |
| Powers | Strength III | Strength III for 30 minutes. |
| Powers | Regeneration III | Regeneration III for 30 minutes. |
| Survival | Heal + Feed | Full health, hunger, saturation, air, and no fire. |
| Survival | Reset Player | Turns off flight, speed, and all menu effects. |
| Item Drops | Item buttons | Gives 16 diamonds, 8 netherite ingots, 16 golden apples, 4 enchanted apples, 1 elytra, 32 cooked beef, 16 ender pearls, 32 fireworks, or 1 Totem of Undying. Leftovers drop at the player's feet. |
| World Controls | Day / Noon / Night | Sets the time in the target player's world. |
| World Controls | Clear / Rain / Thunder | Sets the weather in the target player's world. |

Switches start off each time the menu opens. Use **RESET PLAYER** to clear all effects before you leave.

## API reference

The plugin listens on `http://<bind-address>:8765` by default. All owner endpoints need the header `X-Owner-Key`.

| Method and path | Auth | Result |
| --- | --- | --- |
| `GET /api/v1/health` | No | `{"ok":true,"service":"OwnerCraftMenu","api":1}`. Shows no server name and no key. |
| `GET /api/v1/verify` | Yes | `{"ok":true,"owner":true,"server":"My World","api":1,"players":["Steve"]}` or `403 {"ok":false,"error":"You cannot use it here."}` |
| `POST /api/v1/action` | Yes | Body: `{"action":"fly","player":"Steve","enabled":true}`. Returns `{"ok":true,"message":"..."}` or an error. |

Actions accept these extra fields:

- `fly`, `jump`, `night_vision`, `haste`, `strength`, `regen`: `"enabled": true` or `false`.
- `speed`: `"level": 1` to `5`.
- `give`: `"value"` is one of `diamond`, `netherite`, `golden_apple`, `enchanted_apple`, `elytra`, `beef`, `pearl`, `firework`, `totem`.
- `time`: `"value"` is `day`, `noon`, or `night`.
- `weather`: `"value"` is `clear`, `rain`, or `thunder`.
- `heal` and `reset`: no extra field.

Request bodies are limited to 4096 bytes. The plugin returns 403 without running the executor when the key is missing or wrong.

## Security notes

- The owner key is a password. Do not share it or commit it to a server config that others can read.
- The plugin uses plain HTTP. On an untrusted network, someone who can watch traffic can read the key. Use a trusted LAN, a VPN, or an HTTPS reverse proxy.
- Never expose port `8765` directly to the public internet.
- Only use this menu on servers and worlds that you own or have clear permission to change.
- The APK is signed with a self-signed key. Builds from GitHub Actions use a temporary key, so uninstall an older build before you install a newer one, or keep the same key on your own machine.

## Build it yourself

Requirements:

- JDK 17
- Android SDK with `platforms;android-35` and `build-tools;35.0.0`
- `curl`, `zip`, and `sha256sum`
- Maven is used to resolve the Paper API. If `mvn` is missing, the plugin build downloads Apache Maven 3.9.9 into `build/tools/`.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
bash scripts/test-all.sh
bash scripts/build-all.sh
```

Outputs:

- `dist/OwnerCraftMenu.apk`
- `dist/OwnerCraftMenu-Plugin.jar`

The GitHub Actions workflow in `.github/workflows/build.yml` runs the tests, builds both files, and uploads them as artifacts on every push. To create a release, open **Actions -> Build and release -> Run workflow**, enter a version such as `v1.0.0`, and run it. The workflow creates the tag and attaches both files to a GitHub Release.

## Tests

`scripts/test-all.sh` runs 60 checks with a fake action executor and a real local HTTP server. It covers:

- JSON parsing, escaping, and bad input rejection.
- Address parsing, including default ports, HTTPS, IPv6, and invalid input.
- Good-key verification, wrong-key verification, empty-key verification, and the exact blocked message.
- Wrong-key actions that must run nothing on the server.
- Action results, rejected actions, and executor crashes.
- Public health response leaking no name or key.
- Missing key, wrong method, unknown path, bad JSON, missing fields, and oversized bodies.
- A stopped server failing closed.
- A normal HTML website failing the owner check.

The build also runs `apksigner verify` on the APK.

## Project layout

```text
android/                 Android app resources and Java source
client/                  OwnerClient: shared HTTP client for Android and JVM
plugin/                  Paper plugin, pom.xml, config.yml, plugin.yml
shared/                  MiniJson: dependency-free JSON
tests/                   Protocol and HTTP gate tests
scripts/                 Build and test scripts
.github/workflows/       GitHub Actions build and release workflow
```
