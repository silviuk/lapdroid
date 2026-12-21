package com.antigravity.btbridge;

import static com.antigravity.btbridge.InputAccess.*;

public class InputAccessTest {
    public static void main(String[] args) {
        InputAccess link = new InputAccess();
        for (int value = -128; value < 128; value++) {
            link.fromWindows(value);
            assert !link.is(PHONE);
        }
        link.fromWindows(NONE);
        assert link.confirmPhone(true);
        assert !link.fromWindows(NONE) && link.is(PHONE);
        assert link.fromWindows(PC) && link.is(PC);
        int epoch = link.generation();
        assert !link.confirmPhone(true);
        link.fromWindows(TABLET);
        assert link.is(TABLET) && !link.is(PC);
        link.fromWindows(PC);
        assert epoch != link.generation();
        link.fromWindows(NONE);
        assert link.confirmPhone(true);
        assert link.fromWindows(COMBINED);
        assert link.allows(PC) && link.allows(TABLET) && !link.is(PHONE);
        assert !link.confirmPhone(true);
        link.fromWindows(TABLET);
        assert !link.allows(PC) && link.allows(TABLET);
        link.fromWindows(PC);
        assert link.allows(PC) && !link.allows(TABLET);
        link.fromWindows(255);
        assert !link.allows(PC) && !link.allows(TABLET);
        assert link.confirmPhone(true);
        assert link.confirmPhone(false) && link.is(NONE);
        assert new InputAccess().is(NONE);
        System.out.println("Input permission transitions passed");
    }
}
