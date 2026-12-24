import { system, world } from "@minecraft/server";
import { http, HttpHeader, HttpRequest, HttpRequestMethod } from "@minecraft/server-net";
import { secrets, variables } from "@minecraft/server-admin";

const PACK_VERSION = "1.0.0";
const POLL_INTERVAL_TICKS = 5;
const HTTP_TIMEOUT_SECONDS = 6;
const DEFAULT_BRIDGE_URL = "http://127.0.0.1:8765";

const GIVE_ITEMS = {
    diamond: { id: "diamond", amount: 16, label: "Diamond" },
    netherite: { id: "netherite_ingot", amount: 8, label: "Netherite Ingot" },
    golden_apple: { id: "golden_apple", amount: 16, label: "Golden Apple" },
    enchanted_apple: { id: "enchanted_golden_apple", amount: 4, label: "Enchanted Golden Apple" },
    elytra: { id: "elytra", amount: 1, label: "Elytra" },
    beef: { id: "cooked_beef", amount: 32, label: "Cooked Beef" },
    pearl: { id: "ender_pearl", amount: 16, label: "Ender Pearl" },
    firework: { id: "firework_rocket", amount: 32, label: "Firework Rocket" },
    totem: { id: "totem_of_undying", amount: 1, label: "Totem of Undying" }
};

// Remembers the game mode a player had before Fly switched them to Creative.
const previousModes = new Map();

let bridgeUrl = DEFAULT_BRIDGE_URL;
try {
    const configured = variables.get("owner_bridge_url");
    if (typeof configured === "string" && configured.trim().length > 0) {
        bridgeUrl = configured.trim().replace(/\/+$/, "");
    }
} catch (error) {
    console.warn("[OwnerCraft] owner_bridge_url is not set. Using " + DEFAULT_BRIDGE_URL + ".");
}

let ownerKey = null;
try {
    ownerKey = secrets.get("owner_key");
} catch (error) {
    ownerKey = null;
}

if (!ownerKey) {
    console.warn("[OwnerCraft] Missing owner_key secret. Add it to config/default/secrets.json, then reload the world.");
} else {
    start();
}

function start() {
    let pollInFlight = false;
    let failures = 0;
    system.runInterval(() => {
        if (pollInFlight) {
            return;
        }
        pollInFlight = true;
        pollOnce().then(() => {
            failures = 0;
            pollInFlight = false;
        }, (error) => {
            failures++;
            if (failures === 1 || failures % 40 === 0) {
                console.warn("[OwnerCraft] Bridge poll failed (" + failures + "): " + describeError(error));
            }
            pollInFlight = false;
        });
    }, POLL_INTERVAL_TICKS);
    console.warn("[OwnerCraft] Owner menu pack started. Bridge: " + bridgeUrl);
}

async function pollOnce() {
    const request = buildRequest(HttpRequestMethod.Post, "/api/v1/bedrock/poll", HTTP_TIMEOUT_SECONDS, {
        players: world.getAllPlayers().map((player) => player.name),
        packVersion: PACK_VERSION
    });
    const response = await http.request(request);
    if (response.status !== 200) {
        throw new Error("HTTP " + response.status);
    }
    let body;
    try {
        body = JSON.parse(response.body);
    } catch (error) {
        throw new Error("The bridge sent invalid JSON.");
    }
    const commands = body && Array.isArray(body.commands) ? body.commands : [];
    if (commands.length > 0) {
        system.run(() => {
            for (const command of commands) {
                runAndReport(command);
            }
        });
    }
}

function buildRequest(method, path, timeoutSeconds, body) {
    const request = new HttpRequest(bridgeUrl + path);
    request.method = method;
    request.timeout = timeoutSeconds;
    const headers = [
        new HttpHeader("X-Owner-Key", ownerKey),
        new HttpHeader("Accept", "application/json")
    ];
    if (body !== undefined) {
        headers.push(new HttpHeader("Content-Type", "application/json"));
        request.body = JSON.stringify(body);
    }
    request.headers = headers;
    return request;
}

function runAndReport(command) {
    let result;
    try {
        result = executeAction(command);
    } catch (error) {
        result = fail(describeError(error));
    }
    if (typeof result.message === "string" && result.message.length > 450) {
        result.message = result.message.substring(0, 450);
    }
    reportResult(command.id, result.ok, result.message);
}

function reportResult(id, ok, message) {
    let request;
    try {
        request = buildRequest(HttpRequestMethod.Post, "/api/v1/bedrock/result", HTTP_TIMEOUT_SECONDS, {
            id: id,
            ok: ok,
            message: message
        });
    } catch (error) {
        console.warn("[OwnerCraft] Could not build a result: " + describeError(error));
        return;
    }
    http.request(request).then((response) => {
        if (response.status !== 200) {
            console.warn("[OwnerCraft] Bridge rejected a result with HTTP " + response.status + ".");
        }
    }, (error) => {
        console.warn("[OwnerCraft] Could not send a result: " + describeError(error));
    });
}

function executeAction(command) {
    const action = String(command.action || "").trim().toLowerCase();
    const playerName = String(command.player || "").trim();
    const target = findPlayer(playerName);
    if (!target) {
        return fail("That player is not online. Join the server and refresh.");
    }
    const name = target.name;

    switch (action) {
        case "fly": {
            const enabled = boolValue(command.enabled);
            if (enabled === null) {
                return fail("Missing enabled value.");
            }
            if (enabled) {
                if (!previousModes.has(target.id)) {
                    previousModes.set(target.id, currentModeName(target));
                }
                runCommand(target, "gamemode creative @s");
                return done("Fly enabled for " + name + ". Creative flight is on.");
            }
            const previous = previousModes.has(target.id) ? previousModes.get(target.id) : "survival";
            previousModes.delete(target.id);
            runCommand(target, "gamemode " + previous + " @s");
            return done("Fly disabled for " + name + ".");
        }
        case "speed": {
            const level = intValue(command.level);
            if (level === null || level < 1 || level > 5) {
                return fail("Speed needs a level from 1 to 5.");
            }
            if (level === 1) {
                runCommand(target, "effect @s clear speed");
            } else {
                runCommand(target, "effect @s speed 1800 " + (level - 2) + " true");
            }
            return done("Speed x" + level + " set for " + name + ".");
        }
        case "jump":
            return toggleEffect(target, command, "jump_boost", 1, "Jump Boost II");
        case "night_vision":
            return toggleEffect(target, command, "night_vision", 0, "Night Vision");
        case "haste":
            return toggleEffect(target, command, "haste", 2, "Haste III");
        case "strength":
            return toggleEffect(target, command, "strength", 2, "Strength III");
        case "regen":
            return toggleEffect(target, command, "regeneration", 2, "Regeneration III");
        case "heal": {
            runCommand(target, "effect @s instant_health 1 10 true");
            runCommand(target, "effect @s saturation 1 20 true");
            runCommand(target, "effect @s fire_resistance 2 0 true");
            return done("Healed and fed " + name + ".");
        }
        case "reset": {
            if (previousModes.has(target.id)) {
                runCommand(target, "gamemode " + previousModes.get(target.id) + " @s");
                previousModes.delete(target.id);
            }
            runCommand(target, "effect @s clear");
            return done("Reset " + name + ". Flight mode and all effects are off.");
        }
        case "give":
            return giveItem(target, command);
        case "time": {
            const setting = stringValue(command.value);
            let ticks;
            if (setting === "day") {
                ticks = 1000;
            } else if (setting === "noon") {
                ticks = 6000;
            } else if (setting === "night") {
                ticks = 18000;
            }
            if (ticks === undefined) {
                return fail("Unknown time setting.");
            }
            runCommand(target.dimension, "time set " + ticks);
            return done("Time set to " + setting + " in " + dimensionName(target) + ".");
        }
        case "weather": {
            const setting = stringValue(command.value);
            if (setting !== "clear" && setting !== "rain" && setting !== "thunder") {
                return fail("Unknown weather setting.");
            }
            runCommand(target.dimension, "weather " + setting + " 600");
            return done("Weather set to " + setting + " in " + dimensionName(target) + ".");
        }
        default:
            return fail("Unknown action.");
    }
}

function toggleEffect(target, command, effect, amplifier, label) {
    const enabled = boolValue(command.enabled);
    if (enabled === null) {
        return fail("Missing enabled value.");
    }
    if (enabled) {
        runCommand(target, "effect @s " + effect + " 1800 " + amplifier + " true");
        return done(label + " enabled for " + target.name + " for 30 minutes.");
    }
    runCommand(target, "effect @s clear " + effect);
    return done(label + " disabled for " + target.name + ".");
}

function giveItem(target, command) {
    const key = stringValue(command.value);
    const item = key === null ? null : GIVE_ITEMS[key];
    if (!item) {
        return fail("Unknown item.");
    }
    runCommand(target, "give @s " + item.id + " " + item.amount);
    return done(item.label + " x" + item.amount + " given to " + target.name + ".");
}

function findPlayer(name) {
    if (!name) {
        return undefined;
    }
    return world.getAllPlayers().find((player) => player.name === name);
}

function runCommand(origin, command) {
    origin.runCommand(command);
}

function currentModeName(target) {
    try {
        const mode = String(target.getGameMode()).toLowerCase();
        if (mode === "survival" || mode === "adventure" || mode === "creative" || mode === "spectator") {
            return mode;
        }
    } catch (error) {
        // Fall back to survival when the game mode cannot be read.
    }
    return "survival";
}

function dimensionName(target) {
    try {
        return String(target.dimension.id).replace("minecraft:", "");
    } catch (error) {
        return "the world";
    }
}

function boolValue(value) {
    return typeof value === "boolean" ? value : null;
}

function intValue(value) {
    return typeof value === "number" && Number.isInteger(value) ? value : null;
}

function stringValue(value) {
    return typeof value === "string" ? value.trim().toLowerCase() : null;
}

function done(message) {
    return { ok: true, message: message };
}

function fail(message) {
    return { ok: false, message: message };
}

function describeError(error) {
    if (error && typeof error.message === "string" && error.message.length > 0) {
        return error.message;
    }
    return String(error);
}
