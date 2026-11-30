package ru.terentjev.controller.model;

import java.util.List;

public class ApiUploadResult {
    private final String folder;
    private final List<ApiBook> books;

    public ApiUploadResult(String folder, List<ApiBook> books) {
        this.folder = folder;
        this.books = books;
    }

    public String getFolder() {
        return folder;
    }

    public List<ApiBook> getBooks() {
        return books;
    }
}
