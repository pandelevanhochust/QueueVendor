package com.favorifoto.queue.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.favorifoto.queue.service.ApiException;
import com.favorifoto.queue.service.BoardService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Atomic board actions. Every response carries the resulting board as {"state": {...revision...}}. */
@RestController
public class BoardController {
    private final BoardService board;
    private final Auth auth;

    public BoardController(BoardService board, Auth auth) {
        this.board = board;
        this.auth = auth;
    }

    @PostMapping("/api/board/bookings")
    public Map<String, Object> book(@RequestBody JsonNode body, HttpServletRequest req) {
        auth.requireStaff(req);
        return board.book(text(body, "room"), text(body, "label"), text(body, "time"),
                body.path("rounds").asInt(1), text(body, "name"));
    }

    @PostMapping("/api/board/rounds/{number}/start")
    public Map<String, Object> start(@PathVariable int number, HttpServletRequest req) {
        auth.requireStaff(req);
        return board.start(number);
    }

    @PostMapping("/api/board/rounds/{number}/finish")
    public Map<String, Object> finish(@PathVariable int number, HttpServletRequest req) {
        auth.requireStaff(req);
        return board.finish(number);
    }

    @PostMapping("/api/board/rounds/{number}/expire")
    public Map<String, Object> expire(@PathVariable int number, HttpServletRequest req) {
        auth.requireStaff(req);
        return board.expire(number);
    }

    @PostMapping("/api/board/rounds/{number}/move")
    public Map<String, Object> move(@PathVariable int number, @RequestBody JsonNode body, HttpServletRequest req) {
        Auth.Principal who = auth.requireStaff(req);
        boolean override = body.path("override").asBoolean(false);
        if (override && !who.manager()) throw new ApiException(HttpStatus.UNAUTHORIZED, "Chỉ quản lý mới có thể ghi đè lượt");
        return board.move(number, text(body, "time"), override);
    }

    private static String text(JsonNode body, String field) {
        return body != null && body.path(field).isTextual() ? body.get(field).asText() : null;
    }
}
