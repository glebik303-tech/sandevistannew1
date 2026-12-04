package com.sandevistan;

import net.minecraft.entity.Entity;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Единая проверка «заморожена ли сущность» для сервера и клиента. */
public final class FrozenState {
    /** На клиенте: id замороженных сущностей (приходят с сервера). */
    public static final Set<Integer> CLIENT_IDS = ConcurrentHashMap.newKeySet();

    private FrozenState() {}

    public static boolean isFrozen(Entity e) {
        if (e.getWorld().isClient) {
            return !CLIENT_IDS.isEmpty() && CLIENT_IDS.contains(e.getId());
        }
        return TimeStop.isFrozen(e);
    }
}
