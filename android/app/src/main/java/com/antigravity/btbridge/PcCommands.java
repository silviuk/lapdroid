package com.antigravity.btbridge;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

final class PcCommands {
    private final Consumer<byte[]> send;
    PcCommands(Consumer<byte[]> send) { this.send = send; }

    void chord(int vk, int modifiers) {
        send.accept(Protocol.packet(Protocol.MSG_PC_CHORD, (byte) vk, (byte) modifiers));
    }

    void pen(byte action, byte flags, int x, int y, int pressure, int tilt) {
        send.accept(Protocol.createStylusPacket(action, flags, x, y, pressure, tilt, 0));
    }

    void holdTools(int mask) {
        send.accept(Protocol.packet(Protocol.MSG_PC_TOOL_KEYS, (byte)mask));
    }

    void button(int id, boolean down) {
        send.accept(Protocol.packet(Protocol.MSG_MOUSE_BUTTON, (byte) id,
                down ? Protocol.STATE_DOWN : Protocol.STATE_UP));
    }

    void pair(byte type, int x, int y) {
        x = Math.max(-32768, Math.min(32767, x));
        y = Math.max(-32768, Math.min(32767, y));
        if (x != 0 || y != 0) send.accept(Protocol.packet(type,
                (byte)x, (byte)(x >> 8), (byte)y, (byte)(y >> 8)));
    }

    // A modified printable key is a Windows virtual key, never Unicode text.
    static int shortcut(int c) {
        if (c >= 'a' && c <= 'z') return c - 32;
        if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == ' ') return c;
        int index = ";=,-./`".indexOf(c);
        if (index >= 0) return 0xba + index;
        index = "[\\]'".indexOf(c);
        return index < 0 ? 0 : 0xdb + index;
    }

    void text(String value, int enterMods) {
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\n' && c != '\r' && c != '\t') continue;
            utf8(value.substring(start, i));
            chord(c == '\t' ? 9 : 13, c == '\t' ? 0 : enterMods);
            if (c == '\r' && value.startsWith("\n", i+1)) i++;
            start = i+1;
        }
        utf8(value.substring(start));
    }

    private void utf8(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        for (int start = 0; start < bytes.length;) {
            int end = Math.min(start + 255, bytes.length);
            while (end < bytes.length && (bytes[end] & 0xc0) == 0x80) end--;
            send.accept(Protocol.packet(Protocol.MSG_PC_TEXT,
                    java.util.Arrays.copyOfRange(bytes, start, end)));
            start = end;
        }
    }
}
