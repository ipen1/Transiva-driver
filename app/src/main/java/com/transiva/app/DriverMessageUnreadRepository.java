package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Single source of truth for customer-order unread state across FCM, Trip,
 * native Navigation and DriverChatRoomActivity.
 *
 * The repository intentionally stores counts (not booleans) so every surface
 * can render the same badge and future UI can show exact unread totals.
 */
public final class DriverMessageUnreadRepository {
    private static final String PREFS = "transiva_message_unread_v1";
    private static final String ORDER_PREFIX = "order_";
    private static final String ROOM_ORDER_PREFIX = "room_order_";
    private static final String ROOM_PREFIX = "room_";
    private static final String READ_THROUGH = "read_through_";
    private static final String MESSAGE_IDS = "message_ids_";
    private static final int MAX_UNREAD = 99;

    private DriverMessageUnreadRepository() {}

    public static void markUnread(Context context, String orderId, String roomId) {
        markUnread(context, orderId, roomId, 0);
    }

    public static void markUnread(Context context, String orderId, String roomId, long messageId) {
        if (context == null) return;
        String order = clean(orderId);
        String room = clean(roomId);
        if (order.isEmpty() && room.isEmpty()) return;
        try {
            SharedPreferences p = prefs(context);
            synchronized (p) {
                SharedPreferences.Editor e = p.edit();
                if (!room.isEmpty() && messageId > 0) {
                    if (messageId <= p.getLong(READ_THROUGH + room, 0)) return;
                    java.util.Set<String> ids = new java.util.HashSet<>(
                            p.getStringSet(MESSAGE_IDS + room, java.util.Collections.emptySet()));
                    if (!ids.add(String.valueOf(messageId))) return;
                    if (ids.size() > MAX_UNREAD) {
                        String oldest = java.util.Collections.min(ids,
                                java.util.Comparator.comparingLong(Long::parseLong));
                        ids.remove(oldest);
                    }
                    e.putStringSet(MESSAGE_IDS + room, ids);
                }
                if (!order.isEmpty()) {
                    int previous = Math.max(p.getInt(ORDER_PREFIX + order, 0),
                            room.isEmpty() ? 0 : p.getInt(ROOM_PREFIX + room, 0));
                    e.putInt(ORDER_PREFIX + order, bump(previous));
                }
                if (!room.isEmpty()) {
                    e.putInt(ROOM_PREFIX + room, bump(p.getInt(ROOM_PREFIX + room, 0)));
                    if (!order.isEmpty()) {
                        String previous = p.getString(ROOM_ORDER_PREFIX + room, "");
                        if (!previous.isEmpty() && !previous.equals(order)) e.remove(ORDER_PREFIX + previous);
                        e.putString(ROOM_ORDER_PREFIX + room, order);
                    }
                }
                e.apply();
            }
        } catch (Throwable t) {
            TransivaDiagnostics.error(context, "message", "UNREAD_MARK_FAILED", t);
        }
    }

    public static void markRead(Context context, String orderId, String roomId) {
        if (context == null) return;
        String order = clean(orderId);
        String room = clean(roomId);
        try {
            SharedPreferences p = prefs(context);
            synchronized (p) {
                SharedPreferences.Editor e = p.edit();
                if (!order.isEmpty()) e.remove(ORDER_PREFIX + order);
                if (!room.isEmpty()) {
                    String knownOrder = p.getString(ROOM_ORDER_PREFIX + room, "");
                    if (!knownOrder.isEmpty()) e.remove(ORDER_PREFIX + knownOrder);
                    e.remove(ROOM_PREFIX + room).remove(ROOM_ORDER_PREFIX + room);
                }
                e.apply();
            }
            // Clean legacy navigation flags during migration.
            SharedPreferences.Editor legacy = context.getSharedPreferences("transiva", Context.MODE_PRIVATE).edit();
            if (!order.isEmpty()) legacy.remove("nav_customer_unread_order_" + order);
            if (!room.isEmpty()) legacy.remove("nav_customer_unread_room_" + room);
            legacy.apply();
        } catch (Throwable t) {
            TransivaDiagnostics.error(context, "message", "UNREAD_CLEAR_FAILED", t);
        }
    }

    static boolean alreadyRead(Context context, String room, long id) {
        String key = clean(room);
        return !key.isEmpty() && id > 0 && prefs(context).getLong(READ_THROUGH + key, 0) >= id;
    }

    static void markReadThrough(Context context, String order, String room, long messageId) {
        if (clean(room).isEmpty() || messageId <= 0) return;
        SharedPreferences p = prefs(context);
        synchronized (p) {
            long through = Math.max(messageId, p.getLong(READ_THROUGH + room, 0));
            java.util.Set<String> ids = new java.util.HashSet<>(
                    p.getStringSet(MESSAGE_IDS + room, java.util.Collections.emptySet()));
            ids.removeIf(id -> Long.parseLong(id) <= through);
            SharedPreferences.Editor edit = p.edit().putLong(READ_THROUGH + room, through)
                    .putStringSet(MESSAGE_IDS + room, ids);
            if (ids.isEmpty()) {
                edit.remove(ROOM_PREFIX + room).remove(ROOM_ORDER_PREFIX + room);
                if (!clean(order).isEmpty()) edit.remove(ORDER_PREFIX + order);
            } else {
                edit.putInt(ROOM_PREFIX + room, ids.size());
                if (!clean(order).isEmpty()) edit.putInt(ORDER_PREFIX + order, ids.size());
            }
            edit.apply();
        }
    }

    /** Remove unread state for an order that is no longer active. */
    public static void clearOrder(Context context, String orderId) {
        if (context == null) return;
        String order = clean(orderId);
        if (order.isEmpty()) return;
        try {
            prefs(context).edit().remove(ORDER_PREFIX + order).apply();
        }
        catch (Throwable t) { TransivaDiagnostics.error(context, "message", "UNREAD_ORDER_CLEAR_FAILED", t); }
    }

    /**
     * Dashboard is authoritative for currently active orders. This removes badge
     * counts belonging to cancelled/finished/expired orders so the main Pesan
     * item can never keep a ghost number such as (3).
     */
    public static boolean retainOnlyActiveOrders(Context context, java.util.Set<String> activeOrderIds) {
        if (context == null) return false;
        java.util.Set<String> active = new java.util.HashSet<>();
        if (activeOrderIds != null) for (String id : activeOrderIds) {
            String clean = clean(id); if (!clean.isEmpty()) active.add(clean);
        }
        try {
            SharedPreferences p = prefs(context);
            synchronized (p) {
                SharedPreferences.Editor e = p.edit();
                boolean changed = false;
                for (String key : p.getAll().keySet()) {
                    if (!key.startsWith(ORDER_PREFIX)) continue;
                    String id = key.substring(ORDER_PREFIX.length());
                    if (!active.contains(id)) { e.remove(key); changed = true; }
                }
                if (changed) e.apply();
                return changed;
            }
        } catch (Throwable t) {
            TransivaDiagnostics.error(context, "message", "UNREAD_PRUNE_FAILED", t);
            return false;
        }
    }

    public static int unreadCount(Context context, String orderId, String roomId) {
        if (context == null) return 0;
        String order = clean(orderId);
        String room = clean(roomId);
        try {
            SharedPreferences p = prefs(context);
            int byOrder = order.isEmpty() ? 0 : p.getInt(ORDER_PREFIX + order, 0);
            int byRoom = room.isEmpty() ? 0 : p.getInt(ROOM_PREFIX + room, 0);
            int value = Math.max(byOrder, byRoom);

            // Do not migrate ownerless legacy flags into a newly logged-in account.
            return Math.max(0, Math.min(MAX_UNREAD, value));
        } catch (Throwable t) {
            TransivaDiagnostics.error(context, "message", "UNREAD_READ_FAILED", t);
            return 0;
        }
    }

    public static boolean isUnread(Context context, String orderId, String roomId) {
        return unreadCount(context, orderId, roomId) > 0;
    }

    public static int totalUnread(Context context) {
        if (context == null) return 0;
        try {
            int total = 0;
            for (java.util.Map.Entry<String, ?> entry : prefs(context).getAll().entrySet()) {
                if (!entry.getKey().startsWith(ORDER_PREFIX)) continue;
                Object value = entry.getValue();
                if (value instanceof Integer) total += Math.max(0, (Integer) value);
                if (total >= MAX_UNREAD) return MAX_UNREAD;
            }
            return Math.min(MAX_UNREAD, total);
        } catch (Throwable t) {
            TransivaDiagnostics.error(context, "message", "UNREAD_TOTAL_FAILED", t);
            return 0;
        }
    }

    static void merchantUnread(Context context, String roomId, long id) {
        String room = clean(roomId);
        if (room.isEmpty() || id <= 0) return;
        SharedPreferences preferences = prefs(context);
        synchronized (preferences) {
            if (id <= preferences.getLong("merchant_read_" + room, 0)) return;
            preferences.edit().putLong("merchant_msg_" + room + "|" + id,
                    System.currentTimeMillis() + 3600_000L).apply();
        }
    }

    static void merchantReadThrough(Context context, String roomId, long through) {
        String room = clean(roomId);
        if (room.isEmpty() || through <= 0) return;
        SharedPreferences preferences = prefs(context);
        synchronized (preferences) {
            String watermark = "merchant_read_" + room;
            long previous = preferences.getLong(watermark, 0);
            if (through <= previous) return;
            SharedPreferences.Editor editor = preferences.edit().putLong(watermark, through);
            String prefix = "merchant_msg_" + room + "|";
            for (String key : preferences.getAll().keySet()) {
                if (key.startsWith(prefix) && Long.parseLong(key.substring(prefix.length())) <= through) editor.remove(key);
            }
            editor.apply();
        }
    }

    static int merchantUnreadCount(Context context, String roomId) {
        String room = clean(roomId);
        String prefix = "merchant_msg_" + (room.isEmpty() ? "" : room + "|");
        SharedPreferences preferences = prefs(context);
        synchronized (preferences) {
            long now = System.currentTimeMillis();
            SharedPreferences.Editor expired = null;
            int total = 0;
            for (java.util.Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
                if (!entry.getKey().startsWith(prefix) || !(entry.getValue() instanceof Long)) continue;
                if ((Long) entry.getValue() > now) total++;
                else {
                    if (expired == null) expired = preferences.edit();
                    expired.remove(entry.getKey());
                }
            }
            if (expired != null) expired.apply();
            return total;
        }
    }

    static SharedPreferences prefs(Context context) {
        SessionManager session=new SessionManager(context);
        String id=session.getId();if(id==null||id.isEmpty())id=session.getUserId();
        if(!session.isLoggedIn()||id==null||!id.matches("[0-9]+"))id="none";
        return context.getApplicationContext().getSharedPreferences(PREFS+"_owner_"+id, Context.MODE_PRIVATE);
    }

    private static int bump(int value) { return Math.min(MAX_UNREAD, Math.max(0, value) + 1); }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
