package com.sandevistan.client;

import com.sandevistan.FrozenState;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientState {
    public static boolean installed;
    public static int kills;
    public static final int[] cd = new int[4];
    /** Оставшиеся тики собственной остановки времени и её режим (0 нет, 1 Z, 2 ульт). */
    public static int freezeLeft;
    public static int freezeMode;
    /** Оставшиеся тики киберпсихоза (игрок смотрит на своё тело со стороны). */
    public static int psychLeft;
    /** У кого установлен имплант (рисуем позвоночник). */
    public static final Set<UUID> IMPLANTED = ConcurrentHashMap.newKeySet();
    /** У кого сейчас активен сандевистан: режим 1/2/3. */
    public static final Map<UUID, Integer> ACTIVE = new ConcurrentHashMap<>();
    /** Время (мс) последнего применения каждой способности — для вспышки иконки. */
    public static final long[] useFlash = new long[5];
    public static long flashStart;
    public static int flashColor = 0xFFFFFF;

    private ClientState() {}

    public static void reset() {
        installed = false;
        kills = 0;
        freezeLeft = 0;
        freezeMode = 0;
        psychLeft = 0;
        IMPLANTED.clear();
        ACTIVE.clear();
        FrozenState.CLIENT_IDS.clear();
    }
}
