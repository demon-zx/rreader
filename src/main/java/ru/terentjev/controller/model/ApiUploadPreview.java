package ru.terentjev.controller.model;

import java.util.List;
import java.util.UUID;

public class ApiUploadPreview {
    private final UUID id;
    private final String fileName;
    private final String type;
    private final String title;
    private final String author;
    private final String sequenceName;
    private final Integer sequenceNumber;
    private final long size;
    private final boolean archive;
    private final int booksCount;
    private final List<ApiBook> similar;

    public ApiUploadPreview(
            UUID id,
            String fileName,
            String type,
            String title,
            String author,
            String sequenceName,
            Integer sequenceNumber,
            long size,
            boolean archive,
            int booksCount,
            List<ApiBook> similar
    ) {
        this.id = id;
        this.fileName = fileName;
        this.type = type;
        this.title = title;
        this.author = author;
        this.sequenceName = sequenceName;
        this.sequenceNumber = sequenceNumber;
        this.size = size;
        this.archive = archive;
        this.booksCount = booksCount;
        this.similar = similar;
    }

    public UUID getId() {
        return id;
    }

    public String getFileName() {
        return fileName;
    }

    public String getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() {
        return author;
    }

    public String getSequenceName() {
        return sequenceName;
    }

    public Integer getSequenceNumber() {
        return sequenceNumber;
    }

    public long getSize() {
        return size;
    }

    public boolean isArchive() {
        return archive;
    }

    public int getBooksCount() {
        return booksCount;
    }

    public List<ApiBook> getSimilar() {
        return similar;
    }
}
