package com.antigravity.btbridge;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.MotionEvent;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static com.antigravity.btbridge.Protocol.*;

public final class PcActivity extends ThemedActivity {
    private SharedPreferences prefs;
    private PcEditor editor;
    private PcPad pad;
    private CombinedPad canvas;
    private LinearLayout drawingBar;
    private HorizontalScrollView floating;
    private boolean combined;
    private int held;
    private final Button[] toolButtons = new Button[4];
    private TextView status;
    private LinearLayout controls;
    private final ToggleButton[] toggles = new ToggleButton[4];
    private int mods;
    private LinearLayout favorites, header;
    private boolean expanded;
    private Button padToggle;
    private final String[] defaultNames = {"Copy", "Paste", "Undo", "Select all", "Switch app", "Desktop", "Start", "Undo", "Redo"};
    private final int[] defaultKeys = {'C', 'V', 'Z', 'A', 9, 'D', 91, 'Z', 'Y'};
    private final int[] defaultMasks = {MOD_CTRL, MOD_CTRL, MOD_CTRL, MOD_CTRL, MOD_ALT, MOD_META, 0, MOD_CTRL, MOD_CTRL};

    void vibrateKey(View view) {
        if (option("haptics")) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }
    private BluetoothBridgeService.PcSession session;
    final PcCommands commands = new PcCommands(packet -> {
        BluetoothBridgeService.PcSession current = session;
        if (current != null) current.send(packet);
    });

    int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    boolean option(String key) { return prefs.getBoolean(key, key.equals("palm") || key.equals("haptics") || key.equals("tap") || key.equals("drag")); }
    float speed(String key) { return prefs.getInt(key, 4) / 4f; }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout strip() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        LinearLayout row = new LinearLayout(this);
        scroll.addView(row);
        controls.addView(scroll, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }

    private Button button(LinearLayout row, String name, Runnable action, boolean stretch) {
        Button b = new Button(this);
        b.setText(name);
        b.setAllCaps(false);
        b.setMinWidth(dp(52));
        b.setMinimumWidth(dp(52));
        b.setBackgroundResource(R.drawable.m3_btn_tonal);
        b.setTextColor(getColor(R.color.m3_on_secondary_container));
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setOnClickListener(v -> { vibrateKey(v); action.run(); });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(stretch ? 0 : WRAP_CONTENT, dp(48), stretch ? 1 : 0);
        params.setMargins(dp(2),dp(2),dp(2),dp(2));
        row.addView(b, params);
        return b;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("pc_controls", MODE_PRIVATE);
        LinearLayout root = column();
        root.setPadding(dp(10), dp(4), dp(10), dp(6));
        setContentView(root);

        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, MATCH_PARENT, WRAP_CONTENT);
        button(header, "Back", this::finish, true);
        status = new TextView(this);
        status.setTextSize(13);
        status.setMaxLines(3);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setTextColor(getColor(R.color.m3_primary));
        root.addView(status, MATCH_PARENT, WRAP_CONTENT);
        button(header, "Settings", this::settings, true);

        controls = column();
        root.addView(controls, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        pad = new PcPad(this);
        FrameLayout surface = new FrameLayout(this);
        controls.addView(surface, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        surface.addView(pad, MATCH_PARENT, MATCH_PARENT);
        canvas = new CombinedPad(this, pad);
        surface.addView(canvas, MATCH_PARENT, MATCH_PARENT);
        floating = new HorizontalScrollView(this);
        floating.setBackgroundResource(R.drawable.m3_card_bg);
        drawingBar = new LinearLayout(this);
        floating.addView(drawingBar);
        surface.addView(floating, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        surface.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            floating.setVisibility(combined && !option("hide_strip") && b-t >= dp(120) ? View.VISIBLE : View.GONE);
        });
        LinearLayout mouse = new LinearLayout(this);
        controls.addView(mouse);
        button(mouse, "Left", () -> click(BTN_LEFT), true);
        button(mouse, "Middle", () -> click(BTN_MIDDLE), true);
        button(mouse, "Right", () -> click(BTN_RIGHT), true);

        // Leave the editor and shortcut rows reachable above tall landscape IMEs.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean compact = session != null && !expanded && b - t < dp(312);
            ((View)favorites.getParent()).setVisibility(compact ? View.GONE : View.VISIBLE);
            header.setVisibility(compact ? View.GONE : View.VISIBLE);
            status.setVisibility(compact ? View.GONE : View.VISIBLE);
            mouse.setVisibility(compact ? View.GONE : View.VISIBLE);
        });

        LinearLayout tools = column();
        LinearLayout main = controls;
        controls.addView(tools);
        controls = tools;
        favorites = strip();
        renderFavorites();
        LinearLayout shortcuts = strip();
        String[] names = {"Ctrl", "Alt", "Shift", "Win"};
        int[] bits = {MOD_CTRL, MOD_ALT, MOD_SHIFT, MOD_META};
        for (int i = 0; i < names.length; i++) {
            ToggleButton toggle = toggles[i] = new ToggleButton(this);
            toggle.setTextOff(names[i]);
            toggle.setTextOn(names[i] + " ✓");
            toggle.setChecked(false);
            toggle.setMinWidth(dp(64));
            toggle.setMinimumWidth(dp(64));
            toggle.setPadding(dp(6), 0, dp(6), 0);
            toggle.setAllCaps(false);
            int bit = bits[i];
            toggle.setOnClickListener(v -> {
                vibrateKey(v);
                editor.flush();
                mods = toggle.isChecked() ? mods | bit : mods & ~bit;
                toggle.setChecked((mods & bit) != 0);
            });
            toggle.setOnCheckedChangeListener((v, checked) -> {
                v.setBackgroundResource(checked ? R.drawable.m3_btn_filled_primary : R.drawable.m3_btn_outlined);
                v.setTextColor(getColor(checked ? R.color.m3_on_primary : R.color.m3_primary));
            });
            toggle.setBackgroundResource(R.drawable.m3_btn_outlined);
            toggle.setTextColor(getColor(R.color.m3_primary));
            shortcuts.addView(toggle, WRAP_CONTENT, dp(48));
        }
        button(shortcuts, "Clear", this::clear, false);
        LinearLayout keys = strip();
        String[] labels = {"Esc", "Tab", "←", "↑", "↓", "→", "Del", "Enter", "Home", "End", "PgUp", "PgDn", "Ins", "PrtSc"};
        int[] codes = {27, 9, 37, 38, 40, 39, 46, 13, 36, 35, 33, 34, 45, 44};
        for (int i = 0; i < codes.length; ++i) {
            int code = codes[i];
            button(keys, labels[i], () -> key(code), false);
        }
        for (int i = 1; i <= 12; ++i) {
            int code = 111 + i;
            button(keys, "F" + i, () -> key(code), false);
        }

        LinearLayout input = new LinearLayout(this);
        controls.addView(input);
        controls = main;
        padToggle = button(header, "Pad", () -> {
            expanded = !expanded;
            if (expanded) {
                editor.flush();
                clear();
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(editor.getWindowToken(), 0);
            }
            tools.setVisibility(expanded ? View.GONE : View.VISIBLE);
            padToggle.setText(expanded ? "Keys" : "Pad");
            getWindow().getDecorView().setSystemUiVisibility(expanded ?
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION : View.SYSTEM_UI_FLAG_VISIBLE);
            setHeld(0);
            canvas.reset();
        }, true);
        editor = new PcEditor(this);
        input.addView(editor, new LinearLayout.LayoutParams(0, dp(48), 1));
        button(input, "Choose keyboard", () -> getSystemService(InputMethodManager.class)
                .showInputMethodPicker(), false);
    }

    private String favoriteName(int slot) {
        return prefs.getString("name"+slot, defaultNames[slot]);
    }

    private void renderFavorites() {
        favorites.removeAllViews();
        drawingBar.removeAllViews();
        for (int i=0; i<defaultNames.length; i++) {
            LinearLayout row = i < 7 ? favorites : drawingBar;
            quick(row, favoriteName(i), prefs.getInt("vk"+i, defaultKeys[i]),
                    prefs.getInt("mask"+i, defaultMasks[i]));
            int slot = i;
            row.getChildAt(row.getChildCount()-1).setOnLongClickListener(v -> { editFavorite(slot); return true; });
        }
        String[] names = {"Ctrl", "Alt", "Shift", "Space"};
        int[] bits = {MOD_CTRL, MOD_ALT, MOD_SHIFT, 8};
        for (int i = 0; i < bits.length; i++) {
            int bit = bits[i];
            Button tool = toolButtons[i] = button(drawingBar, names[i], () -> commands.chord(
                    bit == 8 ? 32 : bit == MOD_SHIFT ? 16 : bit == MOD_CTRL ? 17 : 18, 0), false);
            tool.setContentDescription("Hold " + names[i] + " while drawing");
            tool.setOnTouchListener((v,e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        vibrateKey(v);
                        setHeld(held | bit);
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        setHeld(held & ~bit);
                        break;
                }
                return true;
            });
        }
    }

    private void setHeld(int value) {
        if (held == value) return;
        held = value;
        commands.holdTools(value);
        int[] bits = {MOD_CTRL, MOD_ALT, MOD_SHIFT, 8};
        for (int i = 0; i < bits.length; i++) {
            boolean on = (value & bits[i]) != 0;
            toolButtons[i].setBackgroundResource(on ? R.drawable.m3_btn_filled_primary : R.drawable.m3_btn_tonal);
            toolButtons[i].setTextColor(getColor(on ? R.color.m3_on_primary : R.color.m3_on_secondary_container));
        }
    }

    private void configureSurface() {
        pad.setVisibility(combined ? View.GONE : View.VISIBLE);
        canvas.setVisibility(combined ? View.VISIBLE : View.GONE);
        canvas.setLockAspectRatio(!option("stretch"));
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams)floating.getLayoutParams();
        p.gravity = Gravity.CENTER_HORIZONTAL | (option("bottom_strip") ? Gravity.BOTTOM : Gravity.TOP);
        floating.setLayoutParams(p);
        floating.setVisibility(combined && !option("hide_strip") && canvas.getHeight() >= dp(120)
                ? View.VISIBLE : View.GONE);
    }

    private void editFavorite(int slot) {
        setHeld(0);
        LinearLayout form = column();
        form.setPadding(dp(20),dp(8),dp(20),dp(8));
        String[] names = {"Shift", "Ctrl", "Alt", "Win"};
        CheckBox[] modifiers = new CheckBox[4];
        int mask = prefs.getInt("mask"+slot, defaultMasks[slot]);
        for (int i=0; i<4; ++i) {
            modifiers[i] = new CheckBox(this);
            modifiers[i].setText(names[i]);
            modifiers[i].setChecked((mask & (1<<i)) != 0);
            form.addView(modifiers[i]);
        }
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        java.util.ArrayList<Integer> codes = new java.util.ArrayList<>();
        for (char c : "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray()) {
            labels.add(String.valueOf(c)); codes.add((int)c);
        }
        for (int i=1; i<=12; i++) { labels.add("F"+i); codes.add(111+i); }
        java.util.Collections.addAll(labels, "Esc","Tab","Enter","Space","Left","Up","Right","Down","Delete","Start","Home","End","PrtSc");
        java.util.Collections.addAll(codes, 27,9,13,32,37,38,39,40,46,91,36,35,44);
        Spinner key = new Spinner(this);
        key.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        key.setSelection(codes.indexOf(prefs.getInt("vk"+slot,defaultKeys[slot])));
        form.addView(key, MATCH_PARENT, dp(48));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        new AlertDialog.Builder(this).setTitle("Edit " + favoriteName(slot)).setView(scroll)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Reset", (d,w) -> {
                    prefs.edit().remove("mask"+slot).remove("vk"+slot).remove("name"+slot).apply();
                    renderFavorites();
                }).setPositiveButton("Save", (d,w) -> {
                    int bits = 0;
                    String name = "";
                    for (int i=0; i<4; ++i) if (modifiers[i].isChecked()) {
                        bits |= 1<<i;
                        name += names[i] + "+";
                    }
                    int pos = key.getSelectedItemPosition();
                    prefs.edit().putInt("mask"+slot,bits).putInt("vk"+slot,codes.get(pos))
                            .putString("name"+slot,name+labels.get(pos)).apply();
                    renderFavorites();
                }).show();
    }

    private void quick(LinearLayout row, String name, int code, int mask) {
        button(row, name, () -> {
            editor.flush();
            commands.chord(code, mask);
            clear();
        }, false);
    }

    private void clear() {
        mods = 0;
        for (ToggleButton toggle : toggles) toggle.setChecked(false);
    }

    private int enterMods() { return option("ctrl_enter") ? MOD_CTRL : 0; }

    void key(int code) {
        editor.flush();
        commands.chord(code, mods == 0 && code == 13 ? enterMods() : mods);
        if (!option("sticky")) clear();
    }

    void type(String text) {
        if (text.isEmpty()) return;
        if (mods == 0) {
            commands.text(text, enterMods());
            return;
        }
        int c = text.codePointAt(0);
        int vk = c == '\n' || c == '\r' ? 13 : c == '\t' ? 9 : PcCommands.shortcut(c);
        if (vk == 0 || text.length() != Character.charCount(c)) {
            Toast.makeText(this, "Choose one letter, digit or shortcut key", Toast.LENGTH_SHORT).show();
            return;
        }
        commands.chord(vk, mods);
        if (!option("sticky")) clear();
    }

    void click(int id) {
        editor.flush();
        commands.button(id, true);
        commands.button(id, false);
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            BluetoothBridgeService service = BluetoothBridgeService.getInstance();
            boolean linked = service != null && service.isConnected();
            BluetoothBridgeService.PcSession next = linked ? service.pcSession() : null;
            if (next != session) {
                setHeld(0);
                canvas.reset();
                clear();
                editor.getText().clear();
                session = next;
                boolean usePen = next != null && service.tabletAllowed();
                if (usePen && !combined && !expanded) padToggle.performClick();
                combined = usePen;
                configureSurface();
                status.getParent().requestLayout();
                if (session == null) {
                    status.setVisibility(View.VISIBLE);
                    header.setVisibility(View.VISIBLE);
                }
            }
            controls.setVisibility(session == null ? View.GONE : View.VISIBLE);
            String message = combined ? "Pen to draw  ·  Finger to point  ·  Hold a tool while drawing"
                    : session != null ? "Controlling " + service.getConnectedDeviceName()
                    : linked ? "Choose Control PC in Windows."
                    : "Go back and connect to a PC first.";
            if (!message.contentEquals(status.getText())) status.setText(message);

        }
    };

    private BluetoothBridgeService observed;

    @Override protected void onResume() {
        super.onResume();
        observed = BluetoothBridgeService.getInstance();
        if (observed != null) observed.observe(refresh);
        refresh.run();
    }

    @Override protected void onPause() {
        if (observed != null) observed.removeObserver(refresh);
        observed = null;
        setHeld(0);
        canvas.reset();
        session = null;
        controls.setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
        editor.getText().clear();
        clear();
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused && canvas != null) {
            setHeld(0);
            canvas.reset();
        }
    }

    private void settings() {
        LinearLayout options = column();
        options.setPadding(dp(20), dp(8), dp(20), dp(8));
        TextView hint = new TextView(this);
        hint.setText("Hold a favorite to edit it. Swipe the key rows for more shortcuts. Tap modifiers together, then type a single key. Clear resets them.");
        options.addView(hint);
        if (combined) {
            check(options, "palm", "Ignore fingers on the pad near the pen");
            check(options, "stretch", "Use the full pad instead of 16:9");
            check(options, "bottom_strip", "Place drawing shortcuts at the bottom");
            check(options, "hide_strip", "Hide drawing shortcuts");
        }
        slider(options, "pointer", "Pointer speed");
        slider(options, "scroll", "Scroll speed");
        check(options, "haptics", "Haptic feedback");
        check(options, "reverse", "Reverse scrolling");
        check(options, "tap", "Tap to left-click");
        check(options, "drag", "Hold to drag");
        check(options, "sticky", "Keep modifiers until cleared");
        check(options, "ctrl_enter", "Send Ctrl+Enter for plain Enter");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(options);
        new AlertDialog.Builder(this).setTitle("PC controls").setView(scroll)
                .setPositiveButton("Done", null).setOnDismissListener(d -> { canvas.reset(); configureSurface(); }).show();
    }

    private void check(LinearLayout parent, String key, String title) {
        CheckBox box = new CheckBox(this);
        box.setText(title);
        box.setChecked(option(key));
        box.setOnCheckedChangeListener((v, enabled) -> prefs.edit().putBoolean(key, enabled).apply());
        parent.addView(box);
    }

    private void slider(LinearLayout parent, String key, String title) {
        TextView label = new TextView(this);
        parent.addView(label);
        SeekBar bar = new SeekBar(this);
        bar.setMin(1);
        bar.setMax(12);
        bar.setProgress(prefs.getInt(key, 4));
        label.setText(title + " · " + speed(key) + "×");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int value, boolean user) {
                prefs.edit().putInt(key, value).apply();
                label.setText(title + " · " + speed(key) + "×");
            }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        parent.addView(bar);
    }
}
