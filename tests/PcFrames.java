package com.antigravity.btbridge;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import static com.antigravity.btbridge.Protocol.*;

public class PcFrames {
    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        PcCommands pc = new PcCommands(stream::writeBytes);
        pc.chord(PcCommands.shortcut('z'), MOD_CTRL | MOD_SHIFT);
        pc.text("a".repeat(254) + "😀ă\r\n\t", MOD_CTRL);
        pc.pair(MSG_MOUSE_MOVE, -302, 810);
        pc.pair(MSG_MOUSE_WHEEL, -120, 0);
        pc.button(BTN_LEFT, true);
        pc.button(BTN_LEFT, true);
        Files.write(Path.of(args[0]), stream.toByteArray());
    }
}
