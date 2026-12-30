package com.lifeloop.service.impl;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.dto.NoteDtos.NoteRequest;
import com.lifeloop.dto.NoteDtos.NoteResponse;
import com.lifeloop.entity.MemoryNote;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.NoteCategory;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.repository.MemoryNoteRepository;
import com.lifeloop.repository.UserRepository;
import com.lifeloop.service.NoteService;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enforces strict per-user data isolation on every read, update, and delete.
 */
@Service
public class NoteServiceImpl implements NoteService {

    private final MemoryNoteRepository noteRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public NoteServiceImpl(
            MemoryNoteRepository noteRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.noteRepository = noteRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<NoteResponse> listMyNotes(Long ownerId) {
        return noteRepository.findByOwnerIdAndDeletedFalseOrderByPinnedDescUpdatedAtDesc(ownerId)
                .stream()
                .map(NoteResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public NoteResponse getMyNote(Long ownerId, Long noteId, String ipAddress) {
        MemoryNote note = findOwnedNoteOrAuditAndThrow(ownerId, noteId, ipAddress);
        return NoteResponse.from(note);
    }

    @Override
    @Transactional
    public NoteResponse createNote(Long ownerId, NoteRequest request, String ipAddress) {
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        MemoryNote note = new MemoryNote();
        note.setOwner(owner);
        note.setTitle(request.title().trim());
        note.setContent(request.content().trim());
        note.setCategory(request.category() != null ? request.category() : NoteCategory.GENERAL);
        note.setPinned(Boolean.TRUE.equals(request.pinned()));
        note.setArchived(Boolean.TRUE.equals(request.archived()));
        note = noteRepository.save(note);

        eventPublisher.publishEvent(new AuditDomainEvent(
                ownerId, AuditAction.NOTE_CREATED, "MemoryNote", String.valueOf(note.getId()), ipAddress, "Note created"
        ));
        return NoteResponse.from(note);
    }

    @Override
    @Transactional
    public NoteResponse updateNote(Long ownerId, Long noteId, NoteRequest request, String ipAddress) {
        MemoryNote note = findOwnedNoteOrAuditAndThrow(ownerId, noteId, ipAddress);
        note.setTitle(request.title().trim());
        note.setContent(request.content().trim());
        if (request.category() != null) note.setCategory(request.category());
        if (request.pinned() != null) note.setPinned(request.pinned());
        if (request.archived() != null) note.setArchived(request.archived());
        note = noteRepository.save(note);

        eventPublisher.publishEvent(new AuditDomainEvent(
                ownerId, AuditAction.NOTE_UPDATED, "MemoryNote", String.valueOf(note.getId()), ipAddress, "Note updated"
        ));
        return NoteResponse.from(note);
    }

    @Override
    @Transactional
    public void deleteNote(Long ownerId, Long noteId, String ipAddress) {
        MemoryNote note = findOwnedNoteOrAuditAndThrow(ownerId, noteId, ipAddress);
        note.setDeleted(true);
        noteRepository.save(note);

        eventPublisher.publishEvent(new AuditDomainEvent(
                ownerId, AuditAction.NOTE_DELETED, "MemoryNote", String.valueOf(note.getId()), ipAddress, "Note soft-deleted"
        ));
    }

    private MemoryNote findOwnedNoteOrAuditAndThrow(Long ownerId, Long noteId, String ipAddress) {
        return noteRepository.findByIdAndOwnerIdAndDeletedFalse(noteId, ownerId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            ownerId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "MemoryNote", String.valueOf(noteId),
                            ipAddress, "Note not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Note not found.");
                });
    }
}
