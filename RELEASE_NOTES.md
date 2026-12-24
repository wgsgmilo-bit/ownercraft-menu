# OwnerCraft Menu v1.1.0

Owner-only Minecraft cheat menu for Android. This release adds a **Bedrock Dedicated Server (BDS)** version as the main option. The Paper/Java version from v1.0.0 is still included and works with the same app.

## Downloads

- `OwnerCraftMenu.apk` - Android 8.0+ menu app. Works with Bedrock and Paper. Uninstall an older build before installing this one.
- `OwnerCraftMenu-BedrockBridge.jar` - Bedrock bridge (Java 17+). Runs next to BDS.
- `OwnerCraftMenu-Bedrock.mcpack` - Bedrock behavior pack. Polls the bridge and runs approved actions.
- `OwnerCraftMenu-Plugin.jar` - Paper 1.20.4 plugin (Java 17+). Alternate option for Java Edition.

## Bedrock quick start (tested on BDS 1.26.70.3 and 1.26.71.1)

1. Turn on the **Beta APIs** experiment for the world. The pack needs `@minecraft/server-net` and `@minecraft/server-admin`. See the README for two ways to enable it.
2. Extract `OwnerCraftMenu-Bedrock.mcpack` into `<bds>/behavior_packs/OwnerCraftMenu_BP/` and add the pack to `worlds/<level-name>/world_behavior_packs.json`:
   ```json
   [{"pack_id":"047d9c0b-f8a7-48c7-b84a-e91b44f07e7c","version":[1,0,0]}]
   ```
3. Create the BDS config files in `<bds>/config/default/`:
   - `permissions.json` allows `@minecraft/server`, `@minecraft/server-net`, and `@minecraft/server-admin`.
   - `variables.json` sets `owner_bridge_url` (default `http://127.0.0.1:8765`).
   - `secrets.json` sets `owner_key` to the key from the bridge.
   The README has the exact file contents. Copies are also in `bedrock/config/` in the repository.
4. Set `allow-cheats=true` in `server.properties`.
5. Start the bridge with `java -jar OwnerCraftMenu-BedrockBridge.jar`. First start creates `bedrock-bridge.properties` and prints the owner key. Copy that key to `secrets.json`, then start BDS.
6. Install `OwnerCraftMenu.apk`, enter the bridge address and key, tap **CHECK ACCESS**, join the world, pick your player, and use the menu.

## Highlights

- **You cannot use it here.** lock screen when the owner key is missing or wrong.
- **Fail closed on Bedrock:** the bridge answers with HTTP 403 and a message ending in `You cannot use it here.` if the pack is offline, has not polled for 10 seconds, or does not answer an action within 6 seconds.
- Owner key check on every action, on both Bedrock and Paper.
- The owner key is kept out of the pack script. The pack reads it from BDS `secrets.json` and sends it in the `X-Owner-Key` header.
- Same actions on both versions: Fly, Speed x1-x5, Jump Boost II, Night Vision, Haste III, Strength III, Regeneration III, Heal + Feed, Reset Player, item drops, time, and weather.
- Bedrock Fly uses Creative mode and remembers the previous game mode. Fly off and Reset restore it.
- The app now shows the bridge's blocked reason when the Bedrock world is not connected.
- Tests: 104 Java checks and 65 Bedrock pack checks, plus JSON and JavaScript syntax checks.
- Real BDS check: the pack loaded in BDS 1.26.70.3 and 1.26.71.1, and the real pack-to-bridge poll/verify handshake returned `owner:true`. In-game action execution with a real Minecraft client was not tested.

## Bedrock notes

- Works only on a Bedrock Dedicated Server that you control. `@minecraft/server-net` and `@minecraft/server-admin` do not run in normal single-player or LAN worlds.
- Beta APIs must stay on for the world. Future BDS updates can change these Script API modules.
- Speed x1 clears the Speed effect. x2 to x5 give Speed I to Speed IV.
- Heal + Feed uses instant health, saturation, and 2 seconds of fire resistance.
- Reset restores the stored game mode and clears all effects.
- Keep the bridge port (default TCP `8765`) on a private network or VPN. Do not expose it to the public internet.

## Paper quick start (kept from v1.0.0)

1. Put `OwnerCraftMenu-Plugin.jar` in your Paper 1.20.4 server's `plugins/` folder and start the server.
2. Run `ownercraft key` in the server console, or copy `owner-key` from `plugins/OwnerCraftMenu/config.yml`.
3. Make TCP port `8765` reachable only on your LAN or VPN.
4. Install `OwnerCraftMenu.apk`, enter your server address and key, and tap **CHECK ACCESS**.
5. Join the server in Minecraft, pick your player name, and use the menu.

See the repository README for full setup, API, and security notes.
