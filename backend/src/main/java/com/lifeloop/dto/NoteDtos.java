package com.lifeloop.dto;

import com.lifeloop.entity.MemoryNote;
import com.lifeloop.enums.NoteCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public class NoteDtos {

    public record NoteRequest(
            @NotBlank(message = "Title is required")
            @Size(max = 200, message = "Title must be at most 200 characters")
            String title,

            @NotBlank(message = "Content is required")
            @Size(max = 20000, message = "Content is too long")
            String content,

            NoteCategory category,
            Boolean pinned,
            Boolean archived
    ) {}

    public record NoteResponse(
            Long id,
            String title,
            String content,
            NoteCategory category,
            boolean pinned,
            boolean archived,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static NoteResponse from(MemoryNote note) {
            return new NoteResponse(
                    note.getId(),
                    note.getTitle(),
                    note.getContent(),
                    note.getCategory(),
                    note.isPinned(),
                    note.isArchived(),
                    note.getCreatedAt(),
                    note.getUpdatedAt()
            );
        }
    }
}
