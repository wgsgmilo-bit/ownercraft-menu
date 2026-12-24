import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, "..", "..");
const packScript = path.join(root, "bedrock", "OwnerCraftMenu_BP", "scripts", "main.js");

const KEY = "test-owner-key-0123456789";

let passed = 0;
function check(condition, name) {
    if (!condition) {
        throw new Error("FAILED: " + name);
    }
    passed++;
    console.log("PASS  " + name);
}

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "ownercraft-pack-"));

function writeModule(name, indexJs) {
    const dir = path.join(tmp, "node_modules", "@minecraft", name);
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(path.join(dir, "package.json"), JSON.stringify({
        name: "@minecraft/" + name,
        type: "module",
        main: "index.js"
    }));
    fs.writeFileSync(path.join(dir, "index.js"), indexJs);
    return pathToFileURL(path.join(dir, "index.js")).href;
}

try {
    fs.writeFileSync(path.join(tmp, "package.json"), JSON.stringify({ type: "module" }));
    fs.mkdirSync(path.join(tmp, "pack"), { recursive: true });
    fs.copyFileSync(packScript, path.join(tmp, "pack", "main.js"));

    const serverUrl = writeModule("server", `
export const intervals = [];
export const worldState = { players: [] };
export const system = {
    runInterval(callback, ticks) {
        intervals.push({ callback, ticks });
        return intervals.length;
    },
    run(callback) {
        callback();
        return intervals.length + 1;
    },
    runTimeout(callback, ticks) {
        callback();
        return 1;
    },
    currentTick: 0
};
export const world = {
    getAllPlayers() {
        return worldState.players;
    }
};
`);

    const netUrl = writeModule("server-net", `
export const httpState = { requests: [], responder: null };
export const HttpRequestMethod = {
    Delete: "Delete",
    Get: "Get",
    Head: "Head",
    Patch: "Patch",
    Post: "Post",
    Put: "Put"
};
export class HttpHeader {
    constructor(key, value) {
        this.key = key;
        this.value = value;
    }
}
export class HttpRequest {
    constructor(uri) {
        this.uri = uri;
        this.method = "Get";
        this.headers = [];
        this.body = "";
        this.timeout = 0;
    }
}
function resolveValue(value) {
    if (value && typeof value === "object" && typeof value.__secret === "string") {
        return value.__secret;
    }
    return value;
}
export const http = {
    request(request) {
        const record = {
            uri: request.uri,
            method: request.method,
            timeout: request.timeout,
            headers: Object.fromEntries(request.headers.map((header) => [header.key, resolveValue(header.value)])),
            body: request.body ? JSON.parse(request.body) : undefined
        };
        httpState.requests.push(record);
        if (typeof httpState.responder !== "function") {
            return Promise.reject(new Error("no responder"));
        }
        return Promise.resolve().then(() => httpState.responder(record));
    }
};
`);

    const adminUrl = writeModule("server-admin", `
export const adminState = {
    variables: { owner_bridge_url: "http://127.0.0.1:8765" },
    secrets: { owner_key: { __secret: "${KEY}" } }
};
export const variables = {
    get(name) {
        return adminState.variables[name];
    }
};
export const secrets = {
    get(name) {
        return adminState.secrets[name];
    }
};
`);

    const server = await import(serverUrl);
    const net = await import(netUrl);
    const admin = await import(adminUrl);

    function makePlayer(name, id, mode, dimensionId) {
        const player = {
            name,
            id,
            mode: mode || "Survival",
            commands: [],
            dimensionCommands: [],
            getGameMode() {
                return this.mode;
            },
            runCommand(command) {
                this.commands.push(command);
                const match = /^gamemode ([a-z]+) @s$/.exec(command);
                if (match) {
                    this.mode = match[1].charAt(0).toUpperCase() + match[1].slice(1);
                }
                return { successCount: 1 };
            },
            dimension: {
                id: dimensionId || "minecraft:overworld",
                runCommand(command) {
                    player.dimensionCommands.push(command);
                    return { successCount: 1 };
                }
            }
        };
        return player;
    }

    const steve = makePlayer("Steve", "player-steve", "Survival");
    const alex = makePlayer("Alex", "player-alex", "Adventure", "minecraft:the_nether");
    server.worldState.players = [steve, alex];

    async function flush() {
        for (let i = 0; i < 12; i++) {
            await new Promise((resolve) => setTimeout(resolve, 0));
        }
    }

    const defaultResponder = (request) => {
        if (request.uri.endsWith("/api/v1/bedrock/poll")) {
            return { status: 200, body: JSON.stringify({ ok: true, commands: [] }) };
        }
        if (request.uri.endsWith("/api/v1/bedrock/result")) {
            return { status: 200, body: JSON.stringify({ ok: true }) };
        }
        throw new Error("Unexpected request: " + request.uri);
    };
    net.httpState.responder = defaultResponder;

    await import(pathToFileURL(path.join(tmp, "pack", "main.js")).href);
    check(server.intervals.length === 1, "pack: registers one poll loop");
    check(server.intervals[0].ticks === 5, "pack: polls every 5 ticks");

    async function pollWith(commands) {
        const queued = Array.isArray(commands) ? commands : [];
        net.httpState.responder = (request) => {
            if (request.uri.endsWith("/api/v1/bedrock/poll")) {
                return { status: 200, body: JSON.stringify({ ok: true, commands: queued }) };
            }
            if (request.uri.endsWith("/api/v1/bedrock/result")) {
                return { status: 200, body: JSON.stringify({ ok: true }) };
            }
            throw new Error("Unexpected request: " + request.uri);
        };
        const before = net.httpState.requests.length;
        server.intervals[0].callback();
        await flush();
        const requests = net.httpState.requests.slice(before);
        const results = new Map();
        for (const request of requests) {
            if (request.uri.endsWith("/api/v1/bedrock/result")) {
                results.set(request.body.id, request.body);
            }
        }
        return { requests, results };
    }

    // First poll request shape.
    const first = await pollWith([]);
    const firstPoll = first.requests.find((request) => request.uri.endsWith("/api/v1/bedrock/poll"));
    check(Boolean(firstPoll), "poll: sends POST poll request");
    check(firstPoll.uri === "http://127.0.0.1:8765/api/v1/bedrock/poll", "poll: uses bridge URL from variables");
    check(firstPoll.method === "Post", "poll: uses POST");
    check(firstPoll.timeout === 6, "poll: sets timeout");
    check(firstPoll.headers["X-Owner-Key"] === KEY, "poll: sends owner key from secret");
    check(firstPoll.headers["Content-Type"] === "application/json", "poll: sends JSON content type");
    assert.deepEqual(firstPoll.body, { players: ["Steve", "Alex"], packVersion: "1.0.0" });
    check(true, "poll: sends online player list and pack version");
    check(first.requests.length === 1, "poll: empty poll sends no result");

    // Batch one: movement, powers, heal, item, time, weather.
    const batch = [
        { id: 1, action: "fly", player: "Steve", enabled: true },
        { id: 2, action: "speed", player: "Steve", level: 3 },
        { id: 3, action: "jump", player: "Steve", enabled: true },
        { id: 4, action: "night_vision", player: "Steve", enabled: true },
        { id: 5, action: "haste", player: "Steve", enabled: true },
        { id: 6, action: "strength", player: "Steve", enabled: true },
        { id: 7, action: "regen", player: "Steve", enabled: true },
        { id: 8, action: "heal", player: "Steve" },
        { id: 9, action: "give", player: "Steve", value: "diamond" },
        { id: 10, action: "time", player: "Steve", value: "day" },
        { id: 11, action: "weather", player: "Steve", value: "rain" }
    ];
    const batchResult = await pollWith(batch);
    assert.deepEqual(steve.commands, [
        "gamemode creative @s",
        "effect @s speed 1800 1 true",
        "effect @s jump_boost 1800 1 true",
        "effect @s night_vision 1800 0 true",
        "effect @s haste 1800 2 true",
        "effect @s strength 1800 2 true",
        "effect @s regeneration 1800 2 true",
        "effect @s instant_health 1 10 true",
        "effect @s saturation 1 20 true",
        "effect @s fire_resistance 2 0 true",
        "give @s diamond 16"
    ]);
    check(true, "actions: fly, speed, effects, heal, and give run the right commands");
    assert.deepEqual(steve.dimensionCommands, ["time set 1000", "weather rain 600"]);
    check(true, "actions: time and weather run in the target player's dimension");
    check(steve.mode === "Creative", "fly: switches the target to Creative mode");
    check(batchResult.results.size === 11, "results: reports every command");
    for (const command of batch) {
        const result = batchResult.results.get(command.id);
        check(Boolean(result) && result.ok === true && typeof result.message === "string" && result.message.length > 0,
            "results: command " + command.id + " is ok");
    }
    check(batchResult.results.get(1).message === "Fly enabled for Steve. Creative flight is on.", "fly: message");
    check(batchResult.results.get(2).message === "Speed x3 set for Steve.", "speed: message");
    check(batchResult.results.get(7).message === "Regeneration III enabled for Steve for 30 minutes.", "regen: message");
    check(batchResult.results.get(9).message === "Diamond x16 given to Steve.", "give: message");
    check(batchResult.results.get(10).message === "Time set to day in overworld.", "time: message");
    check(batchResult.results.get(11).message === "Weather set to rain in overworld.", "weather: message");

    // Fly off restores the stored mode.
    const flyOff = await pollWith([{ id: 12, action: "fly", player: "Steve", enabled: false }]);
    check(steve.commands[steve.commands.length - 1] === "gamemode survival @s", "fly: restores the earlier game mode");
    check(steve.mode === "Survival", "fly: target is back in Survival");
    check(flyOff.results.get(12).message === "Fly disabled for Steve.", "fly: disable message");

    // Toggles off, speed x1, and all item drops.
    steve.commands = [];
    const items = [
        ["diamond", "give @s diamond 16", "Diamond x16 given to Steve."],
        ["netherite", "give @s netherite_ingot 8", "Netherite Ingot x8 given to Steve."],
        ["golden_apple", "give @s golden_apple 16", "Golden Apple x16 given to Steve."],
        ["enchanted_apple", "give @s enchanted_golden_apple 4", "Enchanted Golden Apple x4 given to Steve."],
        ["elytra", "give @s elytra 1", "Elytra x1 given to Steve."],
        ["beef", "give @s cooked_beef 32", "Cooked Beef x32 given to Steve."],
        ["pearl", "give @s ender_pearl 16", "Ender Pearl x16 given to Steve."],
        ["firework", "give @s firework_rocket 32", "Firework Rocket x32 given to Steve."],
        ["totem", "give @s totem_of_undying 1", "Totem of Undying x1 given to Steve."]
    ];
    const secondBatch = [
        { id: 20, action: "speed", player: "Steve", level: 1 },
        { id: 21, action: "jump", player: "Steve", enabled: false },
        { id: 22, action: "night_vision", player: "Steve", enabled: false },
        { id: 23, action: "haste", player: "Steve", enabled: false },
        { id: 24, action: "strength", player: "Steve", enabled: false },
        { id: 25, action: "regen", player: "Steve", enabled: false }
    ];
    items.forEach((entry, index) => {
        secondBatch.push({ id: 30 + index, action: "give", player: "Steve", value: entry[0] });
    });
    const secondResult = await pollWith(secondBatch);
    assert.deepEqual(steve.commands, [
        "effect @s clear speed",
        "effect @s clear jump_boost",
        "effect @s clear night_vision",
        "effect @s clear haste",
        "effect @s clear strength",
        "effect @s clear regeneration",
        ...items.map((entry) => entry[1])
    ]);
    check(true, "actions: toggles off, speed x1, and all item drops use the right commands");
    items.forEach((entry, index) => {
        check(secondResult.results.get(30 + index).message === entry[2], "give: item " + entry[0] + " message");
    });

    // Action errors must be reported, not thrown.
    steve.commands = [];
    const errorBatch = [
        { id: 40, action: "give", player: "Steve", value: "cookie" },
        { id: 41, action: "speed", player: "Steve", level: 9 },
        { id: 42, action: "speed", player: "Steve", level: 2.5 },
        { id: 43, action: "fly", player: "Steve" },
        { id: 44, action: "fly", player: "Ghost", enabled: true },
        { id: 45, action: "time", player: "Steve", value: "midnight" },
        { id: 46, action: "weather", player: "Steve", value: "snow" },
        { id: 47, action: "unknown", player: "Steve" },
        { id: 48, action: "heal", player: "Ghost" }
    ];
    const errorResult = await pollWith(errorBatch);
    const expectedErrors = new Map([
        [40, "Unknown item."],
        [41, "Speed needs a level from 1 to 5."],
        [42, "Speed needs a level from 1 to 5."],
        [43, "Missing enabled value."],
        [44, "That player is not online. Join the server and refresh."],
        [45, "Unknown time setting."],
        [46, "Unknown weather setting."],
        [47, "Unknown action."],
        [48, "That player is not online. Join the server and refresh."]
    ]);
    for (const [id, message] of expectedErrors) {
        const result = errorResult.results.get(id);
        check(result && result.ok === false && result.message === message, "errors: command " + id + " reports " + JSON.stringify(message));
    }
    check(steve.commands.length === 0, "errors: bad commands run nothing");

    // Reset restores the earlier mode for Alex (Adventure) and clears effects.
    alex.commands = [];
    await pollWith([{ id: 50, action: "fly", player: "Alex", enabled: true }]);
    check(alex.mode === "Creative", "fly: Alex moves to Creative");
    alex.commands = [];
    const resetAlex = await pollWith([{ id: 51, action: "reset", player: "Alex" }]);
    assert.deepEqual(alex.commands, ["gamemode adventure @s", "effect @s clear"]);
    check(alex.mode === "Adventure", "reset: Alex returns to Adventure");
    check(resetAlex.results.get(51).message === "Reset Alex. Flight mode and all effects are off.", "reset: message");

    steve.commands = [];
    const resetSteve = await pollWith([{ id: 52, action: "reset", player: "Steve" }]);
    assert.deepEqual(steve.commands, ["effect @s clear"]);
    check(true, "reset: player without Fly only clears effects");

    // A command that throws becomes an error result and does not stop later polls.
    const crash = makePlayer("Crash", "player-crash", "Survival");
    crash.runCommand = () => {
        throw new Error("command failed in test");
    };
    server.worldState.players.push(crash);
    const crashResult = await pollWith([{ id: 53, action: "heal", player: "Crash" }]);
    check(crashResult.results.get(53).ok === false && crashResult.results.get(53).message === "command failed in test",
        "errors: world command failure becomes an error result");
    const afterCrash = await pollWith([]);
    check(afterCrash.requests.some((request) => request.uri.endsWith("/api/v1/bedrock/poll")), "poll: keeps working after a command error");
    server.worldState.players = [steve, alex];

    // Network failure must not stop the poll loop, and overlapping polls are skipped.
    const originalWarn = console.warn;
    const warnings = [];
    console.warn = (...args) => warnings.push(args.join(" "));
    net.httpState.responder = () => ({ status: 403, body: JSON.stringify({ ok: false, error: "You cannot use it here." }) });
    server.intervals[0].callback();
    await flush();
    check(warnings.some((line) => line.includes("Bridge poll failed")), "poll: HTTP 403 logs a warning");
    check(server.intervals[0].callback() === undefined, "poll: loop stays alive after a failure");

    // Overlap guard: hold a poll open and call the interval again.
    let release;
    const held = new Promise((resolve) => {
        release = resolve;
    });
    let heldCalls = 0;
    net.httpState.responder = (request) => {
        if (request.uri.endsWith("/api/v1/bedrock/poll")) {
            heldCalls++;
            return held;
        }
        return { status: 200, body: JSON.stringify({ ok: true }) };
    };
    server.intervals[0].callback();
    server.intervals[0].callback();
    server.intervals[0].callback();
    release({ status: 200, body: JSON.stringify({ ok: true, commands: [] }) });
    await flush();
    check(heldCalls === 1, "poll: skips ticks while a poll is in flight");
    console.warn = originalWarn;

    // A good poll after the failure and overlap tests must work again.
    const finalPoll = await pollWith([{ id: 60, action: "fly", player: "Steve", enabled: true }]);
    check(finalPoll.results.get(60).ok === true, "poll: works again after failures");
    check(steve.mode === "Creative", "fly: works again after failures");

    console.log("ALL BEDROCK PACK TESTS PASSED (" + passed + " checks)");
} finally {
    fs.rmSync(tmp, { recursive: true, force: true });
}
