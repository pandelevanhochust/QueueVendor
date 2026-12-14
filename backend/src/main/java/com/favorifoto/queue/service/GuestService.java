package com.favorifoto.queue.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.entity.GuestLink;
import com.favorifoto.queue.repo.GuestLinkRepository;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GuestService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> RATINGS = Set.of("sad", "neutral", "happy");

    private final GuestLinkRepository links;
    private final StateService state;

    public GuestService(GuestLinkRepository links, StateService state) {
        this.links = links;
        this.state = state;
    }

    @Transactional
    public String createLink(JsonNode body) {
        if (body == null || !body.has("number") || !body.path("number").canConvertToInt()
                || !body.hasNonNull("room") || !body.hasNonNull("label") || !body.hasNonNull("time")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Thiếu thông tin lượt khách");
        }
        byte[] raw = new byte[18];
        RANDOM.nextBytes(raw);
        GuestLink g = new GuestLink();
        g.setToken(Base64.getUrlEncoder().withoutPadding().encodeToString(raw));
        g.setGuestNumber(body.get("number").asInt());
        g.setName(clip(body.path("name").asText(null), 100));
        g.setRoom(clip(body.get("room").asText(), 100));
        g.setLabel(clip(body.get("label").asText(), 50));
        g.setSlotTime(clip(body.get("time").asText(), 16));
        links.save(g);
        return g.getToken();
    }

    /** {guest, options} for the guest page; room/label/time follow the round if staff moved it. */
    @Transactional(readOnly = true)
    public Map<String, Object> view(String token) {
        GuestLink g = find(token);
        JsonNode options = state.currentOptions();
        String room = g.getRoom(), label = g.getLabel(), time = g.getSlotTime();
        if (options != null && options.isArray()) {
            outer:
            for (JsonNode option : options) {
                Iterator<Map.Entry<String, JsonNode>> slots = option.path("slots").fields();
                while (slots.hasNext()) {
                    Map.Entry<String, JsonNode> s = slots.next();
                    if (s.getValue().path("number").asInt(-1) == g.getGuestNumber()) {
                        room = option.path("room").asText(room);
                        label = option.path("label").asText(label);
                        time = s.getKey();
                        break outer;
                    }
                }
            }
        }
        Map<String, Object> guest = new LinkedHashMap<>();
        guest.put("number", g.getGuestNumber());
        guest.put("name", g.getName());
        guest.put("room", room);
        guest.put("label", label);
        guest.put("time", time);
        if (g.isProfileSet()) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("name", g.getProfileName());
            p.put("firstVisit", g.getFirstVisit());
            p.put("source", g.getSource());
            p.put("social", g.getSocial());
            guest.put("profile", p);
        }
        if (g.getRating() != null) guest.put("rating", g.getRating());
        if (g.getFeedback() != null) guest.put("feedback", g.getFeedback());
        if (g.isFeedbackSubmitted()) guest.put("feedbackSubmitted", true);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("guest", guest);
        out.put("options", anonymised(options, g.getGuestNumber()));
        return out;
    }

    /** The guest page needs slot times/status to compute waits, but not other guests' names. */
    private JsonNode anonymised(JsonNode options, int ownNumber) {
        if (options == null || !options.isArray()) return options;
        JsonNode copy = options.deepCopy();
        for (JsonNode option : copy) {
            for (JsonNode round : option.path("slots")) {
                if (round instanceof com.fasterxml.jackson.databind.node.ObjectNode r
                        && r.path("number").asInt(-1) != ownNumber) {
                    r.put("name", "");
                }
            }
        }
        return copy;
    }

    @Transactional
    public void update(String token, String action, JsonNode body) {
        GuestLink g = find(token);
        switch (action) {
            case "rating" -> {
                String rating = body.path("rating").asText("");
                if (!RATINGS.contains(rating)) throw new ApiException(HttpStatus.BAD_REQUEST, "Đánh giá không hợp lệ");
                g.setRating(rating);
            }
            case "profile" -> {
                JsonNode p = body.get("profile");
                if (p == null || !p.isObject()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "Thông tin khách không hợp lệ");
                }
                g.setProfileSet(true);
                g.setProfileName(clip(p.path("name").asText(null), 100));
                g.setFirstVisit(p.path("firstVisit").isBoolean() ? p.get("firstVisit").asBoolean() : null);
                g.setSource(clip(p.path("source").asText(null), 100));
                g.setSocial(clip(p.path("social").asText(null), 100));
            }
            case "feedback" -> {
                JsonNode f = body.get("feedback");
                if (f == null || !f.isTextual() || f.asText().length() > 1000) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "Góp ý không hợp lệ");
                }
                g.setFeedback(f.asText().trim());
                g.setFeedbackSubmitted(true);
            }
            default -> throw new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy API này");
        }
    }

    /** One row per guest link, for the manager "data storage" view. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> customers() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (GuestLink g : links.findAllByOrderByCreatedAtAsc()) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("token", g.getToken());
            c.put("number", g.getGuestNumber());
            String name = g.getProfileName() != null && !g.getProfileName().isBlank() ? g.getProfileName()
                    : g.getName() != null && !g.getName().isBlank() ? g.getName() : "Khách";
            c.put("name", name);
            c.put("firstVisit", g.getFirstVisit());
            c.put("source", g.getSource());
            c.put("social", g.getSocial());
            c.put("rating", g.getRating());
            c.put("feedback", g.getFeedback() == null ? "" : g.getFeedback());
            c.put("feedbackSubmitted", g.isFeedbackSubmitted());
            out.add(c);
        }
        return out;
    }

    private GuestLink find(String token) {
        return links.findById(token)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy lượt khách này"));
    }

    private static String clip(String v, int max) {
        return v == null ? null : v.length() > max ? v.substring(0, max) : v;
    }
}
