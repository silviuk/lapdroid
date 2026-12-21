package com.antigravity.btbridge;

public class TouchRouterTest {
    public static void main(String[] args) {
        TouchRouter r = new TouchRouter();
        assert !r.blockFingers(true, 1, 1);
        assert r.startPen(17);
        assert !r.startPen(33) && r.penId() == 17;
        assert r.blockFingers(true, 2, 2);
        r.endPen();
        assert r.blockFingers(true, 3, 1);
        assert !r.blockFingers(true, 4, 0);
        assert !r.blockFingers(true, 5, 1);
        r.hover(100, true);
        assert r.blockFingers(true, 120, 1);
        r.blockFingers(true, 200, 0);
        assert !r.blockFingers(true, 500, 1);
        assert r.startPen(4);
        assert !r.blockFingers(false, 510, 2);
        assert r.drawing();
        r.reset();
        assert !r.drawing() && !r.blockFingers(true, 520, 1);
        System.out.println("Mixed pointer routing and palm rejection passed");
    }
}
