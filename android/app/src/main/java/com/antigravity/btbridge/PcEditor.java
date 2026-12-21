package com.antigravity.btbridge;

import android.text.InputType;
import android.view.KeyEvent;
import android.view.inputmethod.*;
import android.widget.EditText;

// Keep only the IME's unfinished composition locally. The focused Windows
// application owns the cursor, selection, and all previously committed text.
final class PcEditor extends EditText {
    private final PcActivity pc;

    PcEditor(PcActivity pc) {
        super(pc);
        this.pc = pc;
        setSingleLine();
        setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        setImeOptions(EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        setTextColor(pc.getColor(R.color.m3_on_surface));
        setHintTextColor(pc.getColor(R.color.m3_on_surface_variant));
        setHint("Tap to type");
        setSaveEnabled(false);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        setTextSize(16);
    }

    void flush() {
        String pending = getText().toString();
        if (!pending.isEmpty()) {
            getText().clear();
            pc.type(pending);
        }
    }

    @Override public InputConnection onCreateInputConnection(EditorInfo info) {
        InputConnection target = super.onCreateInputConnection(info);
        if (target == null) return null;
        return new InputConnectionWrapper(target, false) {
            @Override public boolean commitText(CharSequence text, int cursor) {
                getText().clear();
                pc.type(text.toString());
                return true;
            }

            @Override public boolean commitText(CharSequence text, int cursor, TextAttribute attrs) {
                return commitText(text, cursor);
            }

            @Override public boolean finishComposingText() {
                super.finishComposingText();
                flush();
                return true;
            }

            @Override public boolean deleteSurroundingText(int before, int after) {
                if (getText().length() > 0) return super.deleteSurroundingText(before, after);
                for (int i = 0; i < Math.min(before, 128); ++i) pc.key(8);
                for (int i = 0; i < Math.min(after, 128); ++i) pc.key(46);
                return true;
            }

            @Override public boolean deleteSurroundingTextInCodePoints(int before, int after) {
                if (getText().length() > 0) return super.deleteSurroundingTextInCodePoints(before, after);
                return deleteSurroundingText(before, after);
            }

            @Override public boolean performEditorAction(int action) {
                pc.key(13);
                return true;
            }
        };
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        switch (code) {
            case KeyEvent.KEYCODE_DEL:
                if (length() > 0) return super.onKeyDown(code, event);
                pc.key(8); break;
            case KeyEvent.KEYCODE_FORWARD_DEL: pc.key(46); break;
            case KeyEvent.KEYCODE_ENTER: pc.key(13); break;
            case KeyEvent.KEYCODE_TAB: pc.key(9); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: pc.key(37); break;
            case KeyEvent.KEYCODE_DPAD_UP: pc.key(38); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: pc.key(39); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: pc.key(40); break;
            default:
                int c = event.getUnicodeChar();
                if (c <= 0) return super.onKeyDown(code, event);
                pc.type(new String(Character.toChars(c)));
        }
        return true;
    }
}
