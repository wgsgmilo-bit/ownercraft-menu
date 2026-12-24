# OwnerCraft Menu v1.0.0

Owner-only Minecraft cheat menu for Android, with a Paper server plugin that enforces the ownership check.

## Downloads

- `OwnerCraftMenu.apk` - Android 8.0+ menu app.
- `OwnerCraftMenu-Plugin.jar` - Paper 1.20.4 plugin (Java 17+).

## Highlights

- **You cannot use it here.** lock screen when the owner key is missing, wrong, or the address is a normal/public server.
- Server-side key check on every action, not just in the app.
- Actions: Fly, Speed x1-x5, Jump Boost II, Night Vision, Haste III, Strength III, Regeneration III, Heal + Feed, Reset Player, item drops, time, and weather.
- Target player picker with refresh.
- Built-in protocol and HTTP gate tests (60 checks).
- Self-signed APK. Uninstall an older build before installing a newer one.

## Quick start

1. Put `OwnerCraftMenu-Plugin.jar` in your Paper 1.20.4 server's `plugins/` folder and start the server.
2. Run `ownercraft key` in the server console, or copy `owner-key` from `plugins/OwnerCraftMenu/config.yml`.
3. Make TCP port `8765` reachable only on your LAN or VPN. Do not expose it to the public internet.
4. Install `OwnerCraftMenu.apk`, enter your server address and key, and tap **CHECK ACCESS**.
5. Join the server in Minecraft, pick your player name, and use the menu.

Single-player worlds: host or copy your world on a Paper server you control. A plain single-player or LAN world cannot load the plugin, so the menu stays locked there.

See the repository README for full setup, API, and security notes.
