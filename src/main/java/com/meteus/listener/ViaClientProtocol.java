package com.meteus.listener;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 서버 목록 핑에 남은 Via 클라 프로토콜.
 * Via 는 컴파일 의존성이 없고, Paper 플러그인 클래스로더에서는 바로 보이지 않는다.
 * 없거나 읽기에 실패하면 null 이고, 호출자는 핑이 보고한 프로토콜을 쓴다.
 */
public final class ViaClientProtocol {

    private static final Map<Class<?>, Field[]> CHANNEL_PATHS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Field> USER_CONN_FIELDS = new ConcurrentHashMap<>();

    private ViaClientProtocol() {}

    public static Integer read(Object client) {
        if (client == null) return null;
        ClassLoader loader = viaLoader();
        if (loader == null) return null;
        try {
            Class.forName("com.viaversion.viaversion.api.Via", true, loader);
            Object channel = resolveChannel(client);
            if (channel == null) return null;
            Object pipeline = invoke(channel, "pipeline");
            if (pipeline == null) return null;
            Object handler = invoke(pipeline, "get", new Class<?>[]{String.class}, "via-encoder");
            if (handler == null) {
                handler = invoke(pipeline, "get", new Class<?>[]{String.class}, "via-decoder");
            }
            if (handler == null) return null;
            Object connection = resolveUserConnection(handler);
            if (connection == null) return null;
            Object info = invoke(connection, "getProtocolInfo");
            if (info == null) return null;
            Object version = invokeFirst(info, "protocolVersion", "getProtocolVersion");
            return positive(version);
        } catch (Throwable failed) {
            return null;
        }
    }

    private static ClassLoader viaLoader() {
        try {
            Class.forName("com.viaversion.viaversion.api.Via");
            return ViaClientProtocol.class.getClassLoader();
        } catch (Throwable ignored) {}
        try {
            Plugin via = Bukkit.getPluginManager().getPlugin("ViaVersion");
            if (via != null && via.isEnabled()) return via.getClass().getClassLoader();
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object resolveChannel(Object client) {
        Field[] cached = CHANNEL_PATHS.get(client.getClass());
        if (cached != null) {
            Object cur = client;
            for (Field f : cached) {
                if (cur == null) break;
                try {
                    cur = f.get(cur);
                } catch (Throwable ignored) {
                    cur = null;
                    break;
                }
            }
            if (cur != null) {
                Object ch = invoke(cur, "channel");
                if (ch != null && invoke(ch, "pipeline") != null) return ch;
            }
        }
        List<Field> path = new ArrayList<>();
        Object found = findChannel(client, 0, new IdentityHashMap<>(), path);
        if (found != null) {
            CHANNEL_PATHS.putIfAbsent(client.getClass(), path.toArray(new Field[0]));
        }
        return found;
    }

    private static Object findChannel(Object node, int depth, IdentityHashMap<Object, Boolean> seen, List<Field> path) {
        if (node == null || depth > 4 || seen.put(node, Boolean.TRUE) != null) return null;
        Object direct = invoke(node, "channel");
        if (direct != null && invoke(direct, "pipeline") != null) return direct;
        Class<?> type = node.getClass();
        while (type != null && type != Object.class) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                Class<?> fType = field.getType();
                if (fType.isPrimitive() || fType.isEnum() || fType.isArray()) continue;
                Object child;
                try {
                    field.setAccessible(true);
                    child = field.get(node);
                } catch (Throwable ignored) {
                    continue;
                }
                if (child == null || child instanceof String || child instanceof Number || child instanceof Class<?>) continue;
                path.add(field);
                Object found = findChannel(child, depth + 1, seen, path);
                if (found != null) return found;
                path.remove(path.size() - 1);
            }
            type = type.getSuperclass();
        }
        return null;
    }

    private static Object resolveUserConnection(Object handler) {
        Field cached = USER_CONN_FIELDS.get(handler.getClass());
        if (cached != null) {
            try {
                Object val = cached.get(handler);
                if (val != null) return val;
            } catch (Throwable ignored) {}
        }
        Class<?> type = handler.getClass();
        while (type != null && type != Object.class) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                if (!field.getType().getName().contains("UserConnection")) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(handler);
                    if (value != null) {
                        USER_CONN_FIELDS.putIfAbsent(handler.getClass(), field);
                        return value;
                    }
                } catch (Throwable ignored) {}
            }
            type = type.getSuperclass();
        }
        return null;
    }

    private static Object invoke(Object target, String name) {
        return invoke(target, name, new Class<?>[0]);
    }

    private static Object invoke(Object target, String name, Class<?>[] params, Object... args) {
        if (target == null) return null;
        try {
            Method method = target.getClass().getMethod(name, params);
            return method.invoke(target, args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object invokeFirst(Object target, String... names) {
        for (String name : names) {
            Object value = invoke(target, name);
            if (value != null) return value;
        }
        return null;
    }

    private static Integer positive(Object version) {
        if (version instanceof Number number) {
            int value = number.intValue();
            return value > 0 ? value : null;
        }
        if (version == null) return null;
        Object inner = invoke(version, "getVersion");
        if (inner instanceof Number number) {
            int value = number.intValue();
            return value > 0 ? value : null;
        }
        return null;
    }
}
