package com.ownercraft.plugin;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs every Bukkit call on the main server thread.
 * The owner key is checked by OwnerHttpServer before these methods run.
 */
public final class PaperHackExecutor implements HackExecutor {
    private static final int EFFECT_TICKS = 20 * 60 * 30;
    private static final int SYNC_TIMEOUT_SECONDS = 5;

    private static final Map<String, GiveSpec> GIVE = createGiveMap();

    private final JavaPlugin plugin;

    public PaperHackExecutor(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public List<String> onlinePlayers() {
        return sync(() -> {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
            return names;
        });
    }

    @Override
    public Result execute(String action, Map<String, Object> params) {
        return sync(() -> executeSync(action, params));
    }

    private Result executeSync(String action, Map<String, Object> params) {
        Object playerParam = params.get("player");
        Player target = playerParam instanceof String ? Bukkit.getPlayerExact((String) playerParam) : null;
        if (target == null) {
            return Result.error("That player is not online. Join the server and refresh.");
        }
        String name = target.getName();

        switch (action) {
            case "fly": {
                Boolean enabled = boolParam(params, "enabled");
                if (enabled == null) {
                    return Result.error("Missing enabled value.");
                }
                if (enabled) {
                    target.setAllowFlight(true);
                    target.setFlying(true);
                    return Result.ok("Fly enabled for " + name + ".");
                }
                target.setFlying(false);
                target.setAllowFlight(false);
                return Result.ok("Fly disabled for " + name + ".");
            }
            case "speed": {
                Integer level = intParam(params, "level");
                if (level == null) {
                    return Result.error("Missing speed level.");
                }
                int clamped = Math.max(1, Math.min(5, level));
                target.setWalkSpeed(0.1f * clamped);
                target.setFlySpeed(0.05f * clamped);
                return Result.ok("Speed x" + clamped + " set for " + name + ".");
            }
            case "jump":
                return toggleEffect(target, params, PotionEffectType.JUMP, 1, "Jump Boost II");
            case "night_vision":
                return toggleEffect(target, params, PotionEffectType.NIGHT_VISION, 0, "Night Vision");
            case "haste":
                return toggleEffect(target, params, PotionEffectType.FAST_DIGGING, 2, "Haste III");
            case "strength":
                return toggleEffect(target, params, PotionEffectType.INCREASE_DAMAGE, 2, "Strength III");
            case "regen":
                return toggleEffect(target, params, PotionEffectType.REGENERATION, 2, "Regeneration III");
            case "heal": {
                AttributeInstance maxHealth = target.getAttribute(Attribute.GENERIC_MAX_HEALTH);
                target.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
                target.setFoodLevel(20);
                target.setSaturation(20.0f);
                target.setFireTicks(0);
                target.setRemainingAir(target.getMaximumAir());
                return Result.ok("Healed and fed " + name + ".");
            }
            case "give": {
                String itemKey = stringParam(params, "value");
                GiveSpec spec = itemKey == null ? null : GIVE.get(itemKey);
                if (spec == null) {
                    return Result.error("Unknown item.");
                }
                Material material = Material.matchMaterial(spec.material);
                if (material == null) {
                    return Result.error("This server does not have the item: " + spec.label + ".");
                }
                Map<Integer, ItemStack> leftover = target.getInventory().addItem(new ItemStack(material, spec.amount));
                for (ItemStack extra : leftover.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), extra);
                }
                return Result.ok(spec.label + " x" + spec.amount + " given to " + name + ".");
            }
            case "time": {
                String setting = stringParam(params, "value");
                Long ticks = null;
                if ("day".equals(setting)) {
                    ticks = 1000L;
                } else if ("noon".equals(setting)) {
                    ticks = 6000L;
                } else if ("night".equals(setting)) {
                    ticks = 18000L;
                }
                if (ticks == null) {
                    return Result.error("Unknown time setting.");
                }
                target.getWorld().setTime(ticks);
                return Result.ok("Time set to " + setting + " in " + target.getWorld().getName() + ".");
            }
            case "weather": {
                String setting = stringParam(params, "value");
                org.bukkit.World world = target.getWorld();
                if ("clear".equals(setting)) {
                    world.setStorm(false);
                    world.setThundering(false);
                    world.setWeatherDuration(6000);
                } else if ("rain".equals(setting)) {
                    world.setStorm(true);
                    world.setThundering(false);
                    world.setWeatherDuration(6000);
                } else if ("thunder".equals(setting)) {
                    world.setStorm(true);
                    world.setThundering(true);
                    world.setWeatherDuration(6000);
                    world.setThunderDuration(6000);
                } else {
                    return Result.error("Unknown weather setting.");
                }
                return Result.ok("Weather set to " + setting + " in " + world.getName() + ".");
            }
            case "reset": {
                target.setFlying(false);
                target.setAllowFlight(false);
                target.setWalkSpeed(0.1f);
                target.setFlySpeed(0.05f);
                target.removePotionEffect(PotionEffectType.JUMP);
                target.removePotionEffect(PotionEffectType.NIGHT_VISION);
                target.removePotionEffect(PotionEffectType.FAST_DIGGING);
                target.removePotionEffect(PotionEffectType.INCREASE_DAMAGE);
                target.removePotionEffect(PotionEffectType.REGENERATION);
                return Result.ok("Reset " + name + ". Flight, speed, and menu effects are off.");
            }
            default:
                return Result.error("Unknown action.");
        }
    }

    private Result toggleEffect(Player target, Map<String, Object> params, PotionEffectType type, int amplifier, String label) {
        Boolean enabled = boolParam(params, "enabled");
        if (enabled == null) {
            return Result.error("Missing enabled value.");
        }
        String name = target.getName();
        if (enabled) {
            target.addPotionEffect(new PotionEffect(type, EFFECT_TICKS, amplifier, false, false, true));
            return Result.ok(label + " enabled for " + name + " for 30 minutes.");
        }
        target.removePotionEffect(type);
        return Result.ok(label + " disabled for " + name + ".");
    }

    private <T> T sync(Callable<T> task) {
        if (Bukkit.isPrimaryThread()) {
            try {
                return task.call();
            } catch (Exception e) {
                throw new IllegalStateException("Action failed.", e);
            }
        }
        try {
            return Bukkit.getScheduler().callSyncMethod(plugin, task).get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Action interrupted.", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Action failed.", e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("Action timed out.", e);
        }
    }

    private static Boolean boolParam(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value instanceof Boolean ? (Boolean) value : null;
    }

    private static Integer intParam(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            if (number == Math.rint(number) && number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) {
                return (int) number;
            }
        }
        return null;
    }

    private static String stringParam(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value instanceof String ? ((String) value).trim().toLowerCase(Locale.ROOT) : null;
    }

    private static Map<String, GiveSpec> createGiveMap() {
        Map<String, GiveSpec> map = new LinkedHashMap<>();
        map.put("diamond", new GiveSpec("DIAMOND", 16, "Diamond"));
        map.put("netherite", new GiveSpec("NETHERITE_INGOT", 8, "Netherite Ingot"));
        map.put("golden_apple", new GiveSpec("GOLDEN_APPLE", 16, "Golden Apple"));
        map.put("enchanted_apple", new GiveSpec("ENCHANTED_GOLDEN_APPLE", 4, "Enchanted Golden Apple"));
        map.put("elytra", new GiveSpec("ELYTRA", 1, "Elytra"));
        map.put("beef", new GiveSpec("COOKED_BEEF", 32, "Cooked Beef"));
        map.put("pearl", new GiveSpec("ENDER_PEARL", 16, "Ender Pearl"));
        map.put("firework", new GiveSpec("FIREWORK_ROCKET", 32, "Firework Rocket"));
        map.put("totem", new GiveSpec("TOTEM_OF_UNDYING", 1, "Totem of Undying"));
        return Collections.unmodifiableMap(map);
    }

    private static final class GiveSpec {
        final String material;
        final int amount;
        final String label;

        GiveSpec(String material, int amount, String label) {
            this.material = material;
            this.amount = amount;
            this.label = label;
        }
    }
}
