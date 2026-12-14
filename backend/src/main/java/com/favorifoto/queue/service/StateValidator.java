package com.favorifoto.queue.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Rules applied to a full-board save from a non-manager (staff) device. Ported 1:1 from the old
 * server.py: staff may add waiting rounds, move waiting rounds, and advance statuses
 * (waiting -> on air -> done/remind), but may not delete rounds, rename guests,
 * change room config, or double-book a room (< 10 min apart). Managers bypass this.
 */
final class StateValidator {
    private StateValidator() {}

    private record Ref(int optionIndex, String start, JsonNode round) {}

    private static final Set<String> ALLOWED = Set.of(
            "waiting>on air", "on air>done", "on air>remind", "remind>done");

    static boolean isValid(JsonNode previous, JsonNode incoming) {
        if (previous == null || !previous.isArray()) return true;
        JsonNode updated = incoming.get("options");
        if (updated == null || !updated.isArray() || previous.size() != updated.size()) return false;

        for (int i = 0; i < previous.size(); i++) {
            if (!Objects.equals(text(previous.get(i), "room"), text(updated.get(i), "room"))
                    || !Objects.equals(text(previous.get(i), "label"), text(updated.get(i), "label"))) {
                return false;
            }
        }

        Map<Integer, Ref> oldRounds = collect(previous, null);
        boolean[] duplicate = {false};
        Map<Integer, Ref> newRounds = collect(updated, duplicate);
        if (duplicate[0]) return false;
        if (!newRounds.keySet().containsAll(oldRounds.keySet())) return false;

        for (Map.Entry<Integer, Ref> e : oldRounds.entrySet()) {
            Ref o = e.getValue();
            Ref n = newRounds.get(e.getKey());
            if (o.optionIndex() != n.optionIndex()
                    || !Objects.equals(text(o.round(), "name"), text(n.round(), "name"))) {
                return false;
            }
            String oldStatus = text(o.round(), "status"), newStatus = text(n.round(), "status");
            if (Objects.equals(oldStatus, newStatus)) {
                if ("on air".equals(oldStatus)
                        && o.round().path("startedAt").asLong(0) != n.round().path("startedAt").asLong(0)) {
                    return false;
                }
            } else if (!ALLOWED.contains(oldStatus + ">" + newStatus)) {
                return false;
            }
            if (!o.start().equals(n.start()) && !("waiting".equals(oldStatus) && "waiting".equals(newStatus))) {
                return false;
            }
        }

        for (Map.Entry<Integer, Ref> e : newRounds.entrySet()) {
            Ref n = e.getValue();
            Ref o = oldRounds.get(e.getKey());
            if (o != null && o.start().equals(n.start())) continue;
            if (o == null && !"waiting".equals(text(n.round(), "status"))) return false;
            String room = text(updated.get(n.optionIndex()), "room");
            int startMinute = minutes(n.start());
            for (int oi = 0; oi < updated.size(); oi++) {
                if (!Objects.equals(text(updated.get(oi), "room"), room)) continue;
                Iterator<Map.Entry<String, JsonNode>> slots = updated.get(oi).path("slots").fields();
                while (slots.hasNext()) {
                    Map.Entry<String, JsonNode> s = slots.next();
                    if (s.getValue().path("number").asInt(-1) == e.getKey()) continue;
                    if (Math.abs(startMinute - minutes(s.getKey())) < 10) return false;
                }
            }
        }
        return true;
    }

    private static Map<Integer, Ref> collect(JsonNode options, boolean[] duplicate) {
        Map<Integer, Ref> out = new HashMap<>();
        for (int oi = 0; oi < options.size(); oi++) {
            Iterator<Map.Entry<String, JsonNode>> slots = options.get(oi).path("slots").fields();
            while (slots.hasNext()) {
                Map.Entry<String, JsonNode> s = slots.next();
                int number = s.getValue().path("number").asInt(-1);
                if (out.put(number, new Ref(oi, s.getKey(), s.getValue())) != null && duplicate != null) {
                    duplicate[0] = true;
                }
            }
        }
        return out;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static int minutes(String hhmm) {
        try {
            String[] p = hhmm.split(":");
            return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
        } catch (RuntimeException e) {
            return Integer.MIN_VALUE / 2; // malformed key: never conflicts
        }
    }
}
