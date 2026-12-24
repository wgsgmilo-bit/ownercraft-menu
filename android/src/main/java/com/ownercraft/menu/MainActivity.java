package com.ownercraft.menu;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.ownercraft.client.OwnerClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private enum Screen { CONNECT, BLOCKED, MENU }

    private interface ActionCallback {
        void onResult(boolean ok, String message);
    }

    private static final String PREFS = "ownercraft";
    private static final String PREF_ADDRESS = "last_address";

    private final OwnerClient client = new OwnerClient();
    private final ExecutorService io = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ownercraft-io");
        thread.setDaemon(true);
        return thread;
    });

    private Screen screen = Screen.CONNECT;
    private String verifiedAddress;
    private String verifiedKey;
    private int speedLevel = 1;
    private boolean suppressSwitches;
    private boolean refreshing;
    private int generation = 0;

    private ScrollView rootScroll;
    private TextView statusPill;
    private LinearLayout connectPanel;
    private LinearLayout blockedPanel;
    private LinearLayout menuPanel;
    private EditText serverInput;
    private EditText keyInput;
    private Button connectButton;
    private LinearLayout connectStatusRow;
    private ProgressBar connectProgress;
    private TextView connectStatus;
    private TextView blockedDetail;
    private Button blockedBackButton;
    private TextView verifiedServer;
    private Button disconnectButton;
    private Spinner playerSpinner;
    private Button refreshButton;
    private TextView targetEmpty;
    private TextView menuStatus;
    private LinearLayout hackArea;
    private Switch switchFly;
    private Switch switchJump;
    private Switch switchNightVision;
    private Switch switchHaste;
    private Switch switchStrength;
    private Switch switchRegen;
    private Button btnSpeed;
    private Button btnHeal;
    private Button btnReset;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        serverInput.setText(prefs.getString(PREF_ADDRESS, ""));

        setupListeners();
        clearConnectStatus();
        showScreen(Screen.CONNECT);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        generation++;
        io.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (screen != Screen.CONNECT) {
            returnToConnect();
            return;
        }
        super.onBackPressed();
    }

    private void bindViews() {
        rootScroll = findViewById(R.id.rootScroll);
        statusPill = findViewById(R.id.statusPill);
        connectPanel = findViewById(R.id.connectPanel);
        blockedPanel = findViewById(R.id.blockedPanel);
        menuPanel = findViewById(R.id.menuPanel);
        serverInput = findViewById(R.id.serverInput);
        keyInput = findViewById(R.id.keyInput);
        connectButton = findViewById(R.id.connectButton);
        connectStatusRow = findViewById(R.id.connectStatusRow);
        connectProgress = findViewById(R.id.connectProgress);
        connectStatus = findViewById(R.id.connectStatus);
        blockedDetail = findViewById(R.id.blockedDetail);
        blockedBackButton = findViewById(R.id.blockedBackButton);
        verifiedServer = findViewById(R.id.verifiedServer);
        disconnectButton = findViewById(R.id.disconnectButton);
        playerSpinner = findViewById(R.id.playerSpinner);
        refreshButton = findViewById(R.id.refreshButton);
        targetEmpty = findViewById(R.id.targetEmpty);
        menuStatus = findViewById(R.id.menuStatus);
        hackArea = findViewById(R.id.hackArea);
        switchFly = findViewById(R.id.switchFly);
        switchJump = findViewById(R.id.switchJump);
        switchNightVision = findViewById(R.id.switchNightVision);
        switchHaste = findViewById(R.id.switchHaste);
        switchStrength = findViewById(R.id.switchStrength);
        switchRegen = findViewById(R.id.switchRegen);
        btnSpeed = findViewById(R.id.btnSpeed);
        btnHeal = findViewById(R.id.btnHeal);
        btnReset = findViewById(R.id.btnReset);
    }

    private void setupListeners() {
        connectButton.setOnClickListener(v -> attemptConnect());
        serverInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_NEXT) {
                keyInput.requestFocus();
                return true;
            }
            return false;
        });
        keyInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptConnect();
                return true;
            }
            return false;
        });

        blockedBackButton.setOnClickListener(v -> returnToConnect());
        disconnectButton.setOnClickListener(v -> {
            returnToConnect();
            keyInput.setText("");
            clearConnectStatus();
        });

        refreshButton.setOnClickListener(v -> refreshPlayers());
        playerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateTargetState();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                updateTargetState();
            }
        });

        bindToggle(switchFly, "fly");
        bindToggle(switchJump, "jump");
        bindToggle(switchNightVision, "night_vision");
        bindToggle(switchHaste, "haste");
        bindToggle(switchStrength, "strength");
        bindToggle(switchRegen, "regen");

        btnSpeed.setOnClickListener(v -> cycleSpeed());
        btnHeal.setOnClickListener(v -> sendAction("heal", null, null));
        btnReset.setOnClickListener(v -> sendAction("reset", null, (ok, message) -> {
            if (ok) {
                resetTogglesLocally();
            }
        }));

        bindGive(R.id.btnItemDiamond, "diamond");
        bindGive(R.id.btnItemNetherite, "netherite");
        bindGive(R.id.btnItemGoldenApple, "golden_apple");
        bindGive(R.id.btnItemEnchantedApple, "enchanted_apple");
        bindGive(R.id.btnItemElytra, "elytra");
        bindGive(R.id.btnItemBeef, "beef");
        bindGive(R.id.btnItemPearl, "pearl");
        bindGive(R.id.btnItemFirework, "firework");
        bindGive(R.id.btnItemTotem, "totem");

        bindOneShot(R.id.btnTimeDay, "time", "day");
        bindOneShot(R.id.btnTimeNoon, "time", "noon");
        bindOneShot(R.id.btnTimeNight, "time", "night");
        bindOneShot(R.id.btnWeatherClear, "weather", "clear");
        bindOneShot(R.id.btnWeatherRain, "weather", "rain");
        bindOneShot(R.id.btnWeatherThunder, "weather", "thunder");
    }

    private void bindToggle(Switch toggle, String action) {
        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitches) {
                return;
            }
            sendAction(action, Collections.singletonMap("enabled", isChecked), (ok, message) -> {
                if (!ok) {
                    suppressSwitches = true;
                    toggle.setChecked(!isChecked);
                    suppressSwitches = false;
                }
            });
        });
    }

    private void bindGive(int viewId, String itemKey) {
        Button button = findViewById(viewId);
        button.setOnClickListener(v -> sendAction("give", Collections.singletonMap("value", itemKey), null));
    }

    private void bindOneShot(int viewId, String action, String value) {
        Button button = findViewById(viewId);
        button.setOnClickListener(v -> sendAction(action, Collections.singletonMap("value", value), null));
    }

    private void attemptConnect() {
        final String address = serverInput.getText().toString().trim();
        final String key = keyInput.getText().toString().trim();
        if (address.isEmpty()) {
            showConnectError("Enter the server or world address.");
            serverInput.requestFocus();
            return;
        }
        if (key.isEmpty()) {
            showConnectError("Enter the owner key from the bridge or plugin.");
            keyInput.requestFocus();
            return;
        }

        hideKeyboard();
        setConnectLoading(true);
        final int requestId = ++generation;
        io.execute(() -> {
            final OwnerClient.Result result = client.verify(address, key);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || requestId != generation) {
                    return;
                }
                setConnectLoading(false);
                if (result.ok() && result.ownerVerified()) {
                    unlock(address, key, result);
                } else {
                    showBlocked(result, false);
                }
            });
        });
    }

    private void unlock(String address, String key, OwnerClient.Result result) {
        verifiedAddress = address;
        verifiedKey = key;
        generation++;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_ADDRESS, address).apply();

        String serverName = result.serverName();
        verifiedServer.setText(serverName == null || serverName.isEmpty() ? "Owner Server" : serverName);

        resetTogglesLocally();
        keyInput.setText("");
        clearConnectStatus();
        refreshPlayerList(result.players());
        setMenuStatus("Menu unlocked. Pick a target player and choose an action.", false);
        showScreen(Screen.MENU);
        updateTargetState();
    }

    private void refreshPlayers() {
        if (screen != Screen.MENU || verifiedAddress == null || verifiedKey == null || refreshing) {
            return;
        }
        refreshing = true;
        refreshButton.setEnabled(false);
        refreshButton.setText("...");
        final String address = verifiedAddress;
        final String key = verifiedKey;
        final int requestId = generation;
        setMenuStatus("Checking the owner key and refreshing players...", false);
        io.execute(() -> {
            final OwnerClient.Result result = client.verify(address, key);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || requestId != generation) {
                    return;
                }
                refreshing = false;
                refreshButton.setEnabled(true);
                refreshButton.setText("REFRESH");
                if (result.ok() && result.ownerVerified()) {
                    List<String> newPlayers = result.players();
                    refreshPlayerList(newPlayers);
                    updateTargetState();
                    if (!newPlayers.isEmpty()) {
                        setMenuStatus("Owner check passed. Player list refreshed.", false);
                    }
                } else {
                    showBlocked(result, true);
                }
            });
        });
    }

    private void sendAction(String action, Map<String, ?> extra, ActionCallback callback) {
        final String target = selectedPlayer();
        if (target == null) {
            setMenuStatus("No target player. Join the server, then press REFRESH.", true);
            if (callback != null) {
                callback.onResult(false, "No target player.");
            }
            return;
        }
        if (screen != Screen.MENU || verifiedAddress == null || verifiedKey == null) {
            if (callback != null) {
                callback.onResult(false, "Menu is locked.");
            }
            return;
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("action", action);
        params.put("player", target);
        if (extra != null) {
            params.putAll(extra);
        }

        final String address = verifiedAddress;
        final String key = verifiedKey;
        final int requestId = generation;
        setMenuStatus("Sending " + action.replace('_', ' ') + " for " + target + "...", false);
        io.execute(() -> {
            final OwnerClient.Result result = client.action(address, key, params);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || requestId != generation) {
                    return;
                }
                if (result.ok()) {
                    String message = result.message() == null ? "Done." : result.message();
                    setMenuStatus("OK  " + message, false);
                    if (callback != null) {
                        callback.onResult(true, message);
                    }
                } else if (!result.transportOk || result.unauthorized()) {
                    showBlocked(result, true);
                    if (callback != null) {
                        callback.onResult(false, result.errorMessage());
                    }
                } else {
                    String message = result.errorMessage();
                    setMenuStatus("FAILED  " + message, true);
                    if (callback != null) {
                        callback.onResult(false, message);
                    }
                }
            });
        });
    }

    private void cycleSpeed() {
        final int next = speedLevel >= 5 ? 1 : speedLevel + 1;
        sendAction("speed", Collections.singletonMap("level", next), (ok, message) -> {
            if (ok) {
                speedLevel = next;
                btnSpeed.setText("x" + next);
            }
        });
    }

    private void resetTogglesLocally() {
        suppressSwitches = true;
        switchFly.setChecked(false);
        switchJump.setChecked(false);
        switchNightVision.setChecked(false);
        switchHaste.setChecked(false);
        switchStrength.setChecked(false);
        switchRegen.setChecked(false);
        suppressSwitches = false;
        speedLevel = 1;
        btnSpeed.setText("x1");
    }

    private void showBlocked(OwnerClient.Result result, boolean afterUnlock) {
        generation++;
        verifiedAddress = null;
        verifiedKey = null;
        refreshing = false;
        refreshButton.setEnabled(true);
        refreshButton.setText("REFRESH");
        setPlayerAdapter(Collections.<String>emptyList());
        blockedDetail.setText(blockedMessage(result, afterUnlock));
        showScreen(Screen.BLOCKED);
    }

    private String blockedMessage(OwnerClient.Result result, boolean afterUnlock) {
        if (!result.transportOk) {
            String error = result.errorMessage();
            if (afterUnlock) {
                return "The server stopped answering. The menu is locked. " + error;
            }
            return error + " A public server does not run your owner key, so the menu stays locked.";
        }
        if (result.unauthorized()) {
            String error = result.errorMessage();
            if (afterUnlock) {
                return "The server no longer accepts this owner key, or the Bedrock world stopped. The menu is locked.";
            }
            if (error != null && !error.isEmpty() && !"You cannot use it here.".equals(error)) {
                return error;
            }
            return "The server rejected this owner key. For Bedrock, copy it from bedrock-bridge.properties. For Paper, copy it from plugins/OwnerCraftMenu/config.yml or run /ownercraft key.";
        }
        String error = result.errorMessage();
        if (afterUnlock) {
            return "The server did not confirm ownership again. The menu is locked. " + error;
        }
        if (result.httpStatus >= 200 && result.httpStatus < 300) {
            return error + " A public server cannot pass the owner check, so the menu stays locked.";
        }
        return error + " The menu stays locked.";
    }

    private void returnToConnect() {
        generation++;
        verifiedAddress = null;
        verifiedKey = null;
        refreshing = false;
        refreshButton.setEnabled(true);
        refreshButton.setText("REFRESH");
        setPlayerAdapter(Collections.<String>emptyList());
        setConnectLoading(false);
        clearConnectStatus();
        hideKeyboard();
        showScreen(Screen.CONNECT);
    }

    private void setConnectLoading(boolean loading) {
        connectButton.setEnabled(!loading);
        connectButton.setText(loading ? "CHECKING..." : "CHECK ACCESS");
        serverInput.setEnabled(!loading);
        keyInput.setEnabled(!loading);
        if (loading) {
            connectStatusRow.setVisibility(View.VISIBLE);
            connectProgress.setVisibility(View.VISIBLE);
            connectStatus.setTextColor(getColor(R.color.muted));
            connectStatus.setText("Checking the owner key with the server...");
        } else {
            connectProgress.setVisibility(View.GONE);
            if (screen == Screen.CONNECT && connectStatus.getText().length() > 0
                    && connectStatus.getText().toString().startsWith("Checking")) {
                connectStatusRow.setVisibility(View.GONE);
            }
        }
    }

    private void showConnectError(String message) {
        connectStatusRow.setVisibility(View.VISIBLE);
        connectProgress.setVisibility(View.GONE);
        connectStatus.setTextColor(getColor(R.color.danger));
        connectStatus.setText(message);
    }

    private void clearConnectStatus() {
        connectStatusRow.setVisibility(View.GONE);
        connectProgress.setVisibility(View.GONE);
        connectStatus.setText("");
    }

    private void showScreen(Screen next) {
        screen = next;
        connectPanel.setVisibility(next == Screen.CONNECT ? View.VISIBLE : View.GONE);
        blockedPanel.setVisibility(next == Screen.BLOCKED ? View.VISIBLE : View.GONE);
        menuPanel.setVisibility(next == Screen.MENU ? View.VISIBLE : View.GONE);

        if (next == Screen.MENU) {
            statusPill.setText(R.string.status_owner);
            statusPill.setTextColor(getColor(R.color.accent));
            statusPill.setBackgroundResource(R.drawable.bg_pill_owner);
        } else if (next == Screen.BLOCKED) {
            statusPill.setText(R.string.status_blocked);
            statusPill.setTextColor(getColor(R.color.danger));
            statusPill.setBackgroundResource(R.drawable.bg_pill_blocked);
        } else {
            statusPill.setText(R.string.status_locked);
            statusPill.setTextColor(getColor(R.color.muted));
            statusPill.setBackgroundResource(R.drawable.bg_pill_locked);
        }
        rootScroll.post(() -> rootScroll.scrollTo(0, 0));
    }

    private void refreshPlayerList(List<String> newPlayers) {
        String previous = selectedPlayer();
        setPlayerAdapter(newPlayers);
        int index = previous == null ? -1 : newPlayers.indexOf(previous);
        if (index < 0 && !newPlayers.isEmpty()) {
            index = 0;
        }
        if (index >= 0) {
            playerSpinner.setSelection(index, false);
        }
    }

    private void setPlayerAdapter(List<String> players) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.spinner_item, new ArrayList<>(players));
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        playerSpinner.setAdapter(adapter);
    }

    private String selectedPlayer() {
        Object item = playerSpinner.getSelectedItem();
        return item == null ? null : item.toString();
    }

    private void updateTargetState() {
        boolean hasPlayers = playerSpinner.getAdapter() != null && playerSpinner.getAdapter().getCount() > 0;
        boolean hasTarget = screen == Screen.MENU && hasPlayers && selectedPlayer() != null;
        targetEmpty.setVisibility(hasPlayers ? View.GONE : View.VISIBLE);
        setEnabledRecursive(hackArea, hasTarget);
        hackArea.setAlpha(hasTarget ? 1f : 0.45f);
        playerSpinner.setEnabled(hasTarget);
        if (screen == Screen.MENU && !hasPlayers) {
            setMenuStatus("No player online. Join the server with your Minecraft account, then press REFRESH.", true);
        }
    }

    private void setMenuStatus(String message, boolean error) {
        menuStatus.setText(message);
        menuStatus.setTextColor(getColor(error ? R.color.danger : R.color.accent));
        menuStatus.setBackgroundResource(error ? R.drawable.bg_chip_error : R.drawable.bg_chip);
    }

    private static void setEnabledRecursive(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setEnabledRecursive(group.getChildAt(i), enabled);
            }
        }
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) {
            focus = keyInput;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }
}
