TRSGOKU Auto Pot v2 - Fabric 1.21.1

Default controls (polled directly; not registered in Minecraft Controls):
R = manual healing splash potion throw
H = toggle potion restock
Right Shift = open settings GUI

Change all three keys inside the settings GUI. Click a key button, then press the new key. Escape cancels key capture.

Potion throw sequence: selects a healing splash potion from the hotbar, aims down, uses it on the next tick, then restores the previously selected hotbar slot. The camera pitch is restored after the configured look-down hold.

This is a client-side helper and does not bypass server-side rules or change server-authoritative item-use duration. Build with Java 21 and Gradle 8.8 using: gradle build
