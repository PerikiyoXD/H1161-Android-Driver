package com.h1161.driver.backend;

interface IUhidService {
    boolean createDevice(int maxX, int maxY, int maxPressure);
    void sendStylusReport(
        int x,
        int y,
        int pressure,
        int tiltX,
        int tiltY,
        boolean inRange,
        boolean tipDown,
        boolean btn1,
        boolean btn2
    );
    void sendWheelReport(int wheelDelta);
    void sendKeyboardReport(int modifiers, int hidKeyCode);
    void destroyDevice();
    boolean isDeviceActive();
}
