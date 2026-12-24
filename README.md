# OwnerCraft Menu

An owner-only Minecraft cheat menu for Android. The main version works with **Minecraft Bedrock Dedicated Server (BDS)**. The earlier **Paper (Java Edition)** plugin is kept as a second option and works with the same app.

The app opens a cheat menu only when your own server runs the included Bedrock bridge and behavior pack (or the Paper plugin) with the same owner key. Every action is checked on the server. A public server has no matching bridge, pack, or key, so the app shows:

> **You cannot use it here.**

This is not a modified Minecraft client and not a public-server hack client. It cannot inject code into Minecraft or change a server that does not run your bridge or plugin.

## Download

Get the latest files from [GitHub Releases](https://github.com/wgsgmilo-bit/ownercraft-menu/releases/latest):

| File | What it is |
| --- | --- |
| `OwnerCraftMenu.apk` | Android menu (Android 8.0 or newer). The same app works for Bedrock and Paper. |
| `OwnerCraftMenu-BedrockBridge.jar` | Bedrock bridge. Runs next to BDS on your computer or server (Java 17+). |
| `OwnerCraftMenu-Bedrock.mcpack` | Bedrock behavior pack. Polls the bridge and runs approved actions. |
| `OwnerCraftMenu-Plugin.jar` | Paper 1.20.4 plugin. Alternate option for Java Edition servers. |

## How the lock works (Bedrock)

1. The server owner starts the bridge. On first start it creates `bedrock-bridge.properties` with a random 32-character owner key.
2. The owner puts the same key in the BDS file `config/default/secrets.json` as `owner_key`. The behavior pack reads it through `@minecraft/server-admin` and sends it in the `X-Owner-Key` header. The key is not written in the pack script.
3. The behavior pack polls the bridge every 5 ticks (0.25 seconds). Each poll carries the online player list. The bridge marks the world as connected only when a poll with the correct key arrived in the last 10 seconds.
4. The Android app sends the address and key to the bridge (`/api/v1/verify`). The bridge compares the key and checks that the pack is connected. Only then does it return the server name and player list.
5. If the key is missing or wrong, the bridge answers with HTTP 403 and `You cannot use it here.`. If the pack is offline or has not polled for 10 seconds, the bridge also answers with HTTP 403, with a message that ends in `You cannot use it here.`. The app locks and hides the menu.
6. Every menu action checks the key and the live pack again. The bridge queues the action for the pack and waits up to 6 seconds for the result. If the pack is offline or does not answer in time, the action fails with HTTP 403 and the blocked message.
7. If a public server answers with a normal web page, refuses the connection, or does not confirm ownership, the app shows **You cannot use it here.**

The app never saves the owner key. It saves only the last address.

## Install on Bedrock Dedicated Server

Tested with BDS **1.26.70.3** and **1.26.71.1** on Linux with Java 17. Other 1.26.x versions may work, but are not tested.

### Requirements

- A Bedrock Dedicated Server that you control.
- The world must have the **Beta APIs** experiment on. The pack uses `@minecraft/server-net` and `@minecraft/server-admin`, and BDS allows them only when Beta APIs are active.
- Java 17 or newer for the bridge.
- Your phone must be able to reach the bridge's TCP port (default `8765`), for example on the same Wi-Fi or VPN.

### Step 1: Turn on Beta APIs in the world

BDS has no simple `server.properties` switch for this. Use one of these methods while BDS is stopped, and make a backup of the world first:

- Create a world in a Bedrock client with **Beta APIs** turned on, then copy that world folder into the server's `worlds/` folder. (The Bedrock pack still runs only on BDS, not in the client world.)
- Or edit `worlds/<level-name>/level.dat` with an NBT editor and set:
  - `experiments.gametest` = `1`
  - `experiments_ever_used` = `1`
  - `saved_with_toggled_experiments` = `1`

When the experiment is active, the BDS log shows `Experiment(s) active: gtst`.

### Step 2: Install the behavior pack

1. `OwnerCraftMenu-Bedrock.mcpack` is a ZIP file. Extract it into `<bds>/behavior_packs/OwnerCraftMenu_BP/` so that `manifest.json` and the `scripts/` folder are directly inside `OwnerCraftMenu_BP`.
2. Create or edit `<bds>/worlds/<level-name>/world_behavior_packs.json`:

```json
[
  {
    "pack_id": "047d9c0b-f8a7-48c7-b84a-e91b44f07e7c",
    "version": [1, 0, 0]
  }
]
```

`<level-name>` is the `level-name` value in `server.properties` (default: `Bedrock level`).

### Step 3: Add the BDS config files

Create these files in `<bds>/config/default/`. Copies are also in the repository folder `bedrock/config/`.

`permissions.json`:

```json
{
  "allowed_modules": [
    "@minecraft/server",
    "@minecraft/server-net",
    "@minecraft/server-admin"
  ]
}
```

`variables.json` (use the computer's LAN IP instead of `127.0.0.1` only if the bridge runs on a different computer):

```json
{
  "owner_bridge_url": "http://127.0.0.1:8765"
}
```

`secrets.json` (create this after Step 5, when you have the key):

```json
{
  "owner_key": "PASTE_THE_OWNER_KEY_HERE"
}
```

Keep `secrets.json` private. Do not commit it or share it.

### Step 4: Set `server.properties`

In `<bds>/server.properties`:

```properties
allow-cheats=true
server-port=19132
```

`allow-cheats=true` lets the pack run `/gamemode`, `/effect`, `/give`, `/time`, and `/weather` for players. Keep your normal `online-mode`, allow-list, and other settings as you need them.

### Step 5: Start the bridge

```bash
java -jar OwnerCraftMenu-BedrockBridge.jar
```

On first start, the bridge creates `bedrock-bridge.properties` in the current folder and prints the owner key. Put that key into `<bds>/config/default/secrets.json` as `owner_key`. Then start BDS.

Bridge settings in `bedrock-bridge.properties`:

```properties
display-name=My Bedrock World
bind-address=0.0.0.0
port=8765
owner-key=<generated key>
```

- Restart the bridge after you edit its file.
- `display-name` is the world name shown in the app.
- Keep `owner-key` at least 16 characters.
- You can use `--config path/to/bedrock-bridge.properties` to choose a different config file.
- Run one bridge per BDS world. Do not point two worlds at the same bridge.

### Step 6: Check that the pack is connected

Start BDS and check the log for these lines:

```text
Experiment(s) active: gtst
Pack Stack - [00] OwnerCraft Menu (Bedrock) (id: 047d9c0b-f8a7-48c7-b84a-e91b44f07e7c, version: 1.0.0) @ behavior_packs/OwnerCraftMenu_BP
```

There must be no script error and no warning about a missing `owner_key`.

To check the bridge from the computer that runs it:

```bash
curl -H "X-Owner-Key: PASTE_THE_KEY_HERE" http://127.0.0.1:8765/api/v1/verify
```

A working setup returns JSON with `"ok":true`, `"owner":true`, `"mode":"bedrock"`, and the current player list. If it returns HTTP 403, the pack is not polling the bridge. Check the pack folder, `world_behavior_packs.json`, the Beta APIs experiment, `secrets.json`, and `owner_bridge_url`.

### Step 7: Use the app

1. Copy `OwnerCraftMenu.apk` to your Android phone and allow installs from your file manager or browser when asked.
2. Open **OwnerCraft Menu**.
3. Enter the bridge address and owner key:
   - Same Wi-Fi: `192.168.1.50:8765`
   - Hostname: `menu.example.com` (adds port `8765`)
   - HTTPS proxy: `https://menu.example.com` (uses port `443` unless you add a port)
4. Tap **CHECK ACCESS**.
5. Join your BDS world in Minecraft. In the app, pick your player name and tap **REFRESH** if needed.

If the check fails, the app shows **You cannot use it here.** and the reason. Fix the address, key, or pack, then tap **TRY ANOTHER SERVER OR WORLD**.

### Network safety

- Make TCP port `8765` reachable only from your phone and BDS on a private network or VPN.
- Do not open port `8765` to the public internet. The bridge uses plain HTTP.
- For remote use, put the bridge behind an HTTPS reverse proxy on a private network or VPN, and enter the `https://` address in the app.

### Bedrock limits and behavior

- **Dedicated Server only.** `@minecraft/server-net` and `@minecraft/server-admin` do not run in normal Bedrock single-player or "Open to LAN" worlds. A world hosted on BDS that you control is required.
- **Beta APIs are required.** BDS updates can change the Script API. The pack pins `@minecraft/server` `2.12.0`, `@minecraft/server-net` `1.0.0-beta`, and `@minecraft/server-admin` `1.0.0-beta`.
- **Fly uses Creative mode.** Bedrock has no general `/ability` command (it is Education-only). When Fly is on, the pack stores the player's game mode and switches the player to Creative. Fly off or **RESET PLAYER** restores the stored game mode. Creative also gives other Creative abilities while it is on.
- **Speed boost uses the Speed effect.** x1 clears the effect. x2 to x5 give Speed I to Speed IV.
- **Other toggles use Bedrock effects for 30 minutes.** Jump Boost II, Night Vision, Haste III, Strength III, and Regeneration III.
- **Heal + Feed** uses instant health, saturation, and 2 seconds of fire resistance.
- **Give** uses `/give`, so items that do not fit drop at the player's feet.
- **Time and Weather** apply to the target player's dimension.
- The world must be running and the pack must be polling. When BDS stops, the bridge marks the pack offline after 10 seconds and locks the app.

## Paper plugin (Java Edition, alternate)

Paper 1.20.4 with Java 17+ is the tested version. Other 1.20.x versions may work, but are not tested.

1. Download `OwnerCraftMenu-Plugin.jar` from Releases.
2. Put it in your server's `plugins/` folder and start the server once.
3. Open `plugins/OwnerCraftMenu/config.yml`. Set `display-name` to the name you want in the app. Leave `owner-key` blank to keep the generated key, or set your own key (at least 16 characters). Restart the server after edits.
4. Get the key from `plugins/OwnerCraftMenu/config.yml`, or run this in the server console:
   ```text
   ownercraft key
   ```
5. Check the console for a line like `Owner menu API started on 0.0.0.0:8765`.
6. Keep TCP port `8765` private, as described in **Network safety**. For remote use, use an HTTPS reverse proxy or VPN and enter the `https://` address in the app.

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

The Paper plugin uses the same lock rules: the owner key is checked on verify and on every action, and wrong or missing keys get HTTP 403 with `You cannot use it here.`.

### Own world on Paper

The ownership proof lives in the plugin, so a normal single-player or "Open to LAN" Java world cannot load it. To use the menu on your own Java world, start or copy that world on a Paper server that you control, install the plugin there, and join from Minecraft. That Paper server hosts your world and holds your owner key. Public servers and normal LAN worlds cannot pass the check.

## Menu actions

Pick a target player. The server runs each action on that player and returns a result message. The Android menu is the same for Bedrock and Paper.

| Section | Action | Effect |
| --- | --- | --- |
| Movement | Fly | Turns flight on or off. On Bedrock this switches to Creative and restores the previous game mode when off. |
| Movement | Speed boost | Cycles x1 to x5 walk and fly speed. |
| Movement | Jump Boost II | Jump Boost II for 30 minutes. |
| Powers | Night Vision | Night Vision for 30 minutes. |
| Powers | Haste III | Haste III for 30 minutes. |
| Powers | Strength III | Strength III for 30 minutes. |
| Powers | Regeneration III | Regeneration III for 30 minutes. |
| Survival | Heal + Feed | Full health, hunger, saturation, air, and no fire. |
| Survival | Reset Player | Turns off flight, speed, and all menu effects. On Bedrock it also restores the stored game mode. |
| Item Drops | Item buttons | Gives 16 diamonds, 8 netherite ingots, 16 golden apples, 4 enchanted apples, 1 elytra, 32 cooked beef, 16 ender pearls, 32 fireworks, or 1 Totem of Undying. Leftovers drop at the player's feet. |
| World Controls | Day / Noon / Night | Sets the time in the target player's world (dimension on Bedrock). |
| World Controls | Clear / Rain / Thunder | Sets the weather in the target player's world (dimension on Bedrock). |

Switches start off each time the menu opens. Use **RESET PLAYER** to clear all effects before you leave.

## API reference

All owner endpoints need the header `X-Owner-Key`. Request bodies are limited to 4096 bytes. Errors use `{"ok":false,"error":"..."}`.

### Bedrock bridge (default `http://<bind-address>:8765`)

| Method and path | Auth | Result |
| --- | --- | --- |
| `GET /api/v1/health` | No | `{"ok":true,"service":"OwnerCraftMenu","api":1,"mode":"bedrock"}`. Shows no server name and no key. |
| `GET /api/v1/verify` | Yes | `{"ok":true,"owner":true,"server":"My Bedrock World","api":1,"mode":"bedrock","players":["Steve"]}`. Returns 403 if the key is wrong, the pack is offline, or the last poll is older than 10 seconds. |
| `POST /api/v1/action` | Yes | Body: `{"action":"fly","player":"Steve","enabled":true}`. Returns `{"ok":true,"message":"...","action":"fly","player":"Steve"}`. Returns 403 if the key is wrong, the pack is offline, or no result arrives within 6 seconds. Returns 400 if the pack rejects the action. |
| `POST /api/v1/bedrock/poll` | Yes | Used by the behavior pack. Body: `{"players":["Steve"],"packVersion":"1.0.0"}`. Returns `{"ok":true,"commands":[...]}` and marks the pack as connected. |
| `POST /api/v1/bedrock/result` | Yes | Used by the behavior pack. Body: `{"id":1,"ok":true,"message":"Done."}`. Completes the waiting action. |

Actions accept these extra fields:

- `fly`, `jump`, `night_vision`, `haste`, `strength`, `regen`: `"enabled": true` or `false`.
- `speed`: `"level": 1` to `5`.
- `give`: `"value"` is one of `diamond`, `netherite`, `golden_apple`, `enchanted_apple`, `elytra`, `beef`, `pearl`, `firework`, `totem`.
- `time`: `"value"` is `day`, `noon`, or `night`.
- `weather`: `"value"` is `clear`, `rain`, or `thunder`.
- `heal` and `reset`: no extra field.

On the Paper plugin, `/api/v1/health`, `/api/v1/verify`, and `/api/v1/action` work the same way, without `"mode":"bedrock"` and without the two pack endpoints.

## Security notes

- The owner key is a password. Do not share it, post it, or commit it. Keep `bedrock-bridge.properties` and BDS `config/default/secrets.json` private.
- The bridge and plugin use plain HTTP. On an untrusted network, someone who can watch traffic can read the key. Use a trusted LAN, a VPN, or an HTTPS reverse proxy.
- Never expose port `8765` directly to the public internet.
- Only use this menu on servers and worlds that you own or have clear permission to change.
- On Bedrock, the pack can only run the actions in its script. The bridge queues commands only after the app sends the correct owner key.
- The APK is signed with a self-signed key. Builds from GitHub Actions use a temporary key, so uninstall an older build before you install a newer one, or keep the same key on your own machine.

## Build it yourself

Requirements:

- JDK 17
- Android SDK with `platforms;android-35` and `build-tools;35.0.0`
- Node.js (Node 24 was used for the Bedrock pack tests)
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
- `dist/OwnerCraftMenu-BedrockBridge.jar`
- `dist/OwnerCraftMenu-Bedrock.mcpack`

The GitHub Actions workflow in `.github/workflows/build.yml` runs the tests, builds all four files, and uploads them as artifacts on every push. To create a release, open **Actions -> Build and release -> Run workflow**, enter a version such as `v1.1.0`, and run it. The workflow creates the tag and attaches all four files to a GitHub Release.

## Tests

`scripts/test-all.sh` runs 104 Java checks, 65 Bedrock pack checks, and JSON and JavaScript syntax checks.

Java checks cover:

- JSON parsing, escaping, and bad input rejection.
- Address parsing, including default ports, HTTPS, IPv6, and invalid input.
- Paper plugin gate: good key, wrong key, empty key, exact blocked message, and no executor call on a wrong key.
- Paper action results, rejected actions, executor crashes, and public health leaking no name or key.
- Bedrock bridge: health without secrets, wrong or missing key gets the exact blocked message, offline pack and stale pack get HTTP 403 ending in the blocked message, and a wrong pack key is blocked.
- Bedrock actions: pack poll with player list cleanup, queue → poll → result for success and failure, action timeout getting HTTP 403 with the blocked message and dropping the queued command, malformed requests, oversized bodies, stopped bridge failing closed, and no key leak in verify.

Bedrock pack checks use a Node mock of `@minecraft/server`, `@minecraft/server-net`, and `@minecraft/server-admin`. They cover the poll loop, key header, overlap guard, error recovery, result reporting, and every action: Fly game mode memory, Speed, effect toggles, Heal, Reset, Give items, Time, and Weather.

Development check on real BDS: the pack loaded in BDS 1.26.70.3 and 1.26.71.1, and the real pack → bridge poll/verify handshake returned `owner:true`. Running an action with a real Minecraft client in the game was not tested.

The Android build also runs `apksigner verify` on the APK.

## Project layout

```text
android/                 Android app resources and Java source
client/                  OwnerClient: shared HTTP client for Android and JVM
plugin/                  Paper plugin, pom.xml, config.yml, plugin.yml
bedrock-bridge/          BedrockBridge server and OwnerBedrockBridge launcher
bedrock/                 Bedrock behavior pack and BDS config samples
shared/                  MiniJson: dependency-free JSON
tests/                   Java protocol/gate tests and Bedrock pack tests
scripts/                 Build and test scripts
.github/workflows/       GitHub Actions build and release workflow
```
