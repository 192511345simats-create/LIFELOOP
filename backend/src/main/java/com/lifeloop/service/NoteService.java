package com.lifeloop.service;

import com.lifeloop.dto.NoteDtos.NoteRequest;
import com.lifeloop.dto.NoteDtos.NoteResponse;
import java.util.List;

public interface NoteService {
    List<NoteResponse> listMyNotes(Long ownerId);
    NoteResponse getMyNote(Long ownerId, Long noteId, String ipAddress);
    NoteResponse createNote(Long ownerId, NoteRequest request, String ipAddress);
    NoteResponse updateNote(Long ownerId, Long noteId, NoteRequest request, String ipAddress);
    void deleteNote(Long ownerId, Long noteId, String ipAddress);
}
