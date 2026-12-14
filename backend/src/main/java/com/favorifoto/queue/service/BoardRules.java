package com.favorifoto.queue.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Scheduling rules, enforced on the server so two devices cannot both win the same slot or start two
 * rounds in one room. Mirrors the frontend (src/lib/queue.ts).
 */
final class BoardRules {
    private BoardRules() {}

    /** 10:00 .. 12:00 every 5 minutes; a round occupies two cells (10 minutes). */
    static final List<String> TIMES = new ArrayList<>();
    static {
        for (int i = 0; i < 25; i++) {
            int n = 600 + i * 5;
            TIMES.add(String.format("%02d:%02d", n / 60, n % 60));
        }
    }

    record Loc(int optionIndex, String time, ObjectNode round) {}

    static int minutes(String hhmm) {
        String[] p = hhmm.split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    static Loc find(JsonNode options, int number) {
        for (int i = 0; i < options.size(); i++) {
            Iterator<Map.Entry<String, JsonNode>> slots = options.get(i).path("slots").fields();
            while (slots.hasNext()) {
                Map.Entry<String, JsonNode> e = slots.next();
                if (e.getValue().path("number").asInt(-1) == number && e.getValue() instanceof ObjectNode round) {
                    return new Loc(i, e.getKey(), round);
                }
            }
        }
        return null;
    }

    static int optionIndex(JsonNode options, String room, String label) {
        for (int i = 0; i < options.size(); i++) {
            if (room.equals(options.get(i).path("room").asText()) && label.equals(options.get(i).path("label").asText())) return i;
        }
        return -1;
    }

    /** Rounds in one room (across its options) must start >= 10 minutes apart; finished rounds don't block. */
    static boolean roomStartAvailable(JsonNode options, String room, String time, int ignoredNumber) {
        int index = TIMES.indexOf(time);
        if (index < 0 || index + 1 >= TIMES.size()) return false;
        int target = minutes(time);
        for (JsonNode option : options) {
            if (!room.equals(option.path("room").asText())) continue;
            Iterator<Map.Entry<String, JsonNode>> slots = option.path("slots").fields();
            while (slots.hasNext()) {
                Map.Entry<String, JsonNode> e = slots.next();
                JsonNode r = e.getValue();
                if (r.path("number").asInt(-1) == ignoredNumber || "done".equals(r.path("status").asText())) continue;
                if (Math.abs(minutes(e.getKey()) - target) < 10) return false;
            }
        }
        return true;
    }

    /** A waiting round may start only if nothing else is on air in its room and nothing earlier is unfinished. */
    static boolean canStart(JsonNode options, Loc target) {
        String room = options.get(target.optionIndex()).path("room").asText();
        int targetMinute = minutes(target.time());
        int targetNumber = target.round().path("number").asInt();
        for (JsonNode option : options) {
            if (!room.equals(option.path("room").asText())) continue;
            Iterator<Map.Entry<String, JsonNode>> slots = option.path("slots").fields();
            while (slots.hasNext()) {
                Map.Entry<String, JsonNode> e = slots.next();
                JsonNode r = e.getValue();
                int number = r.path("number").asInt(-1);
                if (number == targetNumber) continue;
                String status = r.path("status").asText();
                if ("on air".equals(status)) return false;
                if ("done".equals(status)) continue;
                int m = minutes(e.getKey());
                if (m < targetMinute || (m == targetMinute && number < targetNumber)) return false;
            }
        }
        return true;
    }
}
