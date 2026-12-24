package com.ownercraft.plugin;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

public final class OwnerCraftPlugin extends JavaPlugin implements CommandExecutor {
    private OwnerHttpServer httpServer;
    private String bindAddress;
    private String displayName;
    private String ownerKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        ownerKey = getConfig().getString("owner-key", "").trim();
        if (ownerKey.length() < 16) {
            ownerKey = generateKey();
            getConfig().set("owner-key", ownerKey);
            saveConfig();
            getLogger().warning("Generated a new owner key. Run /ownercraft key or open plugins/OwnerCraftMenu/config.yml.");
        }

        bindAddress = getConfig().getString("bind-address", "0.0.0.0").trim();
        if (bindAddress.isEmpty()) {
            bindAddress = "0.0.0.0";
        }

        int port = getConfig().getInt("port", 8765);
        if (port < 1 || port > 65535) {
            getLogger().severe("The port in config.yml must be between 1 and 65535.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        displayName = getConfig().getString("display-name", "My World").trim();
        if (displayName.isEmpty()) {
            displayName = "My World";
        }

        try {
            httpServer = new OwnerHttpServer(bindAddress, port, ownerKey, displayName, new PaperHackExecutor(this));
            httpServer.start();
        } catch (IOException | RuntimeException e) {
            getLogger().severe("Could not start the owner menu API on " + bindAddress + ":" + port + ": " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        PluginCommand command = getCommand("ownercraft");
        if (command != null) {
            command.setExecutor(this);
        }

        getLogger().info("Owner menu API started on " + bindAddress + ":" + httpServer.getPort() + " as \"" + displayName + "\".");
    }

    @Override
    public void onDisable() {
        if (httpServer != null) {
            httpServer.stop();
            httpServer = null;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Usage: /ownercraft <key|status>");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("key".equals(sub)) {
            sender.sendMessage("OwnerCraft owner key: " + ownerKey);
            sender.sendMessage("Keep this key secret. Use it only in the OwnerCraft Menu app.");
            return true;
        }
        if ("status".equals(sub)) {
            if (httpServer == null) {
                sender.sendMessage("OwnerCraft Menu is not running.");
                return true;
            }
            sender.sendMessage("OwnerCraft Menu is running on " + bindAddress + ":" + httpServer.getPort()
                    + " as \"" + displayName + "\". Online players: " + getServer().getOnlinePlayers().size() + ".");
            return true;
        }
        sender.sendMessage("Usage: /ownercraft <key|status>");
        return true;
    }

    private static String generateKey() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
