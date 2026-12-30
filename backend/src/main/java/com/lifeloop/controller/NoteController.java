package com.lifeloop.controller;

import com.lifeloop.dto.NoteDtos.NoteRequest;
import com.lifeloop.dto.NoteDtos.NoteResponse;
import com.lifeloop.security.SecurityUtils;
import com.lifeloop.service.NoteService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notes")
public class NoteController {

    private final NoteService noteService;

    public NoteController(NoteService noteService) {
        this.noteService = noteService;
    }

    @GetMapping
    public ResponseEntity<List<NoteResponse>> listMyNotes() {
        return ResponseEntity.ok(noteService.listMyNotes(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/{noteId}")
    public ResponseEntity<NoteResponse> getMyNote(@PathVariable Long noteId, HttpServletRequest request) {
        return ResponseEntity.ok(noteService.getMyNote(
                SecurityUtils.requireCurrentUserId(), noteId, request.getRemoteAddr()
        ));
    }

    @PostMapping
    public ResponseEntity<NoteResponse> createNote(
            @Valid @RequestBody NoteRequest body,
            HttpServletRequest request
    ) {
        NoteResponse created = noteService.createNote(
                SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{noteId}")
    public ResponseEntity<NoteResponse> updateNote(
            @PathVariable Long noteId,
            @Valid @RequestBody NoteRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(noteService.updateNote(
                SecurityUtils.requireCurrentUserId(), noteId, body, request.getRemoteAddr()
        ));
    }

    @DeleteMapping("/{noteId}")
    public ResponseEntity<Void> deleteNote(@PathVariable Long noteId, HttpServletRequest request) {
        noteService.deleteNote(SecurityUtils.requireCurrentUserId(), noteId, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }
}
