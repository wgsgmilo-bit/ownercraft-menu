package com.ownercraft.bridge;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;

/**
 * Command-line entry point for the Bedrock bridge.
 *
 * First start creates bedrock-bridge.properties with a random owner key.
 * Put the same key in the Bedrock Dedicated Server file
 * config/default/secrets.json as owner_key.
 */
public final class OwnerBedrockBridge {
    private static final String DEFAULT_CONFIG = "bedrock-bridge.properties";

    private OwnerBedrockBridge() {
    }

    public static void main(String[] args) {
        Path configPath = Paths.get(DEFAULT_CONFIG);
        if (args.length == 2 && "--config".equals(args[0])) {
            configPath = Paths.get(args[1]);
        } else if (args.length != 0) {
            System.err.println("Usage: java -jar OwnerCraftMenu-BedrockBridge.jar [--config path]");
            System.exit(2);
            return;
        }

        Config config;
        try {
            config = loadOrCreate(configPath);
        } catch (IOException e) {
            System.err.println("Could not read or write the config file: " + e.getMessage());
            System.exit(1);
            return;
        } catch (IllegalArgumentException e) {
            System.err.println("Config error: " + e.getMessage());
            System.exit(2);
            return;
        }

        BedrockBridge bridge = new BedrockBridge(
                config.bindAddress, config.port, config.ownerKey, config.displayName);
        try {
            bridge.start();
        } catch (IOException | RuntimeException e) {
            System.err.println("Could not start the bridge on " + config.bindAddress + ":" + config.port
                    + ": " + e.getMessage());
            System.exit(1);
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(bridge::stop, "ownercraft-bedrock-shutdown"));

        System.out.println("OwnerCraft Bedrock bridge started on " + config.bindAddress + ":"
                + bridge.getPort() + " as \"" + config.displayName + "\".");
        System.out.println("Config file: " + configPath.toAbsolutePath());
        System.out.println("Owner key: " + config.ownerKey);
        System.out.println("Copy the key to the Bedrock server file config/default/secrets.json as owner_key.");
        System.out.println("Keep the key secret. Use only on a private network or VPN.");
    }

    private static Config loadOrCreate(Path path) throws IOException {
        Properties props = new Properties();
        boolean existed = Files.exists(path);
        if (existed) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("The config file is not valid.");
            }
        }

        String displayName = clean(props.getProperty("display-name"), "My Bedrock World");
        String bindAddress = clean(props.getProperty("bind-address"), "0.0.0.0");
        int port = parsePort(props.getProperty("port"));
        String ownerKey = props.getProperty("owner-key", "").trim();
        boolean changed = !existed;
        if (ownerKey.length() < 16) {
            ownerKey = generateKey();
            changed = true;
        }

        if (changed) {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String text = "# OwnerCraft Menu Bedrock bridge settings.\n"
                    + "# Restart the bridge after you change this file.\n"
                    + "# Keep owner-key secret.\n"
                    + "display-name=" + oneLine(displayName) + "\n"
                    + "bind-address=" + oneLine(bindAddress) + "\n"
                    + "port=" + port + "\n"
                    + "owner-key=" + ownerKey + "\n";
            Files.writeString(path, text, StandardCharsets.UTF_8);
        }
        return new Config(displayName, bindAddress, port, ownerKey);
    }

    private static String clean(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = value.trim();
        return text.isEmpty() ? fallback : text;
    }

    private static int parsePort(String value) {
        if (value == null || value.trim().isEmpty()) {
            return 8765;
        }
        int port;
        try {
            port = Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("port must be a number from 1 to 65535.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port must be a number from 1 to 65535.");
        }
        return port;
    }

    private static String generateKey() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String oneLine(String value) {
        return value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static final class Config {
        final String displayName;
        final String bindAddress;
        final int port;
        final String ownerKey;

        Config(String displayName, String bindAddress, int port, String ownerKey) {
            this.displayName = displayName;
            this.bindAddress = bindAddress;
            this.port = port;
            this.ownerKey = ownerKey;
        }
    }
}
