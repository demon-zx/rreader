import {ajax} from "./common.js";

const API = '/api/v1/admin/upload';
const ADD_LABEL = 'Добавить в библиотеку';

let eFile;
let eUploading;
let eAlert;
let ePreview;
let eFileName;
let eBookType;
let eBookTitle;
let eBookAuthor;
let eBookSequence;
let eSequenceLabel;
let eBookSize;
let eArchiveLabel;
let eArchiveCount;
let eSimilar;
let eFolder;
let eFolders;
let eAdd;
let eCancel;
let eSuccess;
let eSuccessMessage;
let eNext;

let pendingId = null;

/**
 * Форматирует размер файла в байтах.
 *
 * @param {number|string} value размер в байтах
 * @returns {string}
 */
function formatSize(value) {
    const bytes = Number(value);
    if (!Number.isFinite(bytes) || bytes < 0) {
        return '—';
    }
    const units = ['Б', 'КБ', 'МБ', 'ГБ', 'ТБ'];
    let size = bytes;
    let unit = 0;
    while (size >= 1024 && unit < units.length - 1) {
        size /= 1024;
        unit++;
    }
    const digits = unit === 0 || size >= 100 ? 0 : 1;
    return `${size.toFixed(digits)} ${units[unit]}`;
}

function escapeHtml(value) {
    return String(value ?? '')
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
}

/**
 * Достаёт понятное сообщение об ошибке из ответа сервера.
 *
 * @param {Error} error ошибка ajax
 * @returns {string}
 */
function errorMessage(error) {
    let message = error && error.message ? error.message : String(error);
    const index = message.indexOf('{');
    if (index >= 0) {
        try {
            const body = JSON.parse(message.slice(index));
            if (body.message) {
                message = body.message;
            }
        } catch (ignored) {
            // ответ не JSON — оставляем исходный текст
        }
    }
    return message;
}

function showAlert(message, type = 'danger') {
    eAlert.className = `alert alert-${type}`;
    eAlert.textContent = message;
}

function hideAlert() {
    eAlert.className = 'alert d-none';
    eAlert.textContent = '';
}

function showUploading(uploading) {
    eUploading.classList.toggle('d-none', !uploading);
    eFile.disabled = uploading;
}

function showAdding(adding) {
    eAdd.disabled = adding;
    eCancel.disabled = adding;
    if (adding) {
        eAdd.innerHTML = '<span class="spinner-border spinner-border-sm" role="status" aria-hidden="true"></span> Добавление…';
    } else {
        eAdd.textContent = ADD_LABEL;
    }
}

function hidePreview() {
    ePreview.classList.add('d-none');
}

function hideSuccess() {
    eSuccess.classList.add('d-none');
}

function renderSimilar(books) {
    if (!books || !books.length) {
        eSimilar.innerHTML = '<div class="list-group-item text-body-secondary">Похожих книг не найдено</div>';
        return;
    }
    eSimilar.innerHTML = books
            .map(book => {
                const sequence = book.sequenceName
                        ? ` · ${escapeHtml(book.sequenceName)}${book.sequenceNumber != null ? ` #${book.sequenceNumber}` : ''}`
                        : '';
                return `<a class="list-group-item list-group-item-action" href="/view?id=${book.id}" target="_blank" rel="noopener">`
                        + `<div class="d-flex justify-content-between align-items-start gap-2">`
                        + `<div class="similar-title">`
                        + `<div class="fw-semibold">${escapeHtml(book.title)}</div>`
                        + `<small class="text-body-secondary">${escapeHtml(book.author)}${sequence}</small>`
                        + `</div>`
                        + `<span class="badge text-bg-secondary flex-shrink-0">${escapeHtml(book.type)} · ${formatSize(book.size)}</span>`
                        + `</div>`
                        + `</a>`;
            })
            .join('');
}

function renderPreview(preview) {
    eFileName.textContent = preview.fileName;
    eBookType.textContent = preview.type;
    eBookTitle.textContent = preview.title || '—';
    eBookAuthor.textContent = preview.author || '—';
    if (preview.sequenceName) {
        eSequenceLabel.classList.remove('d-none');
        eBookSequence.classList.remove('d-none');
        eBookSequence.textContent = `${preview.sequenceName}${preview.sequenceNumber != null ? ` #${preview.sequenceNumber}` : ''}`;
    } else {
        eSequenceLabel.classList.add('d-none');
        eBookSequence.classList.add('d-none');
    }
    eBookSize.textContent = formatSize(preview.size);
    if (preview.archive) {
        eArchiveLabel.classList.remove('d-none');
        eArchiveCount.classList.remove('d-none');
        eArchiveCount.textContent = String(preview.booksCount);
    } else {
        eArchiveLabel.classList.add('d-none');
        eArchiveCount.classList.add('d-none');
    }
    renderSimilar(preview.similar);
    ePreview.classList.remove('d-none');
    ePreview.scrollIntoView({behavior: 'smooth', block: 'start'});
}

/**
 * Отменяет текущую загрузку на сервере.
 *
 * @param {boolean} resetFile очищать ли поле выбора файла
 */
function cancelPending(resetFile = true) {
    const id = pendingId;
    pendingId = null;
    hidePreview();
    if (resetFile) {
        eFile.value = '';
    }
    if (id) {
        ajax(`${API}/${id}`, {method: 'DELETE'})
                .catch(() => {
                    // временный файл будет удалён по расписанию
                });
    }
}

function uploadFile(file) {
    if (!file) {
        return;
    }
    if (pendingId) {
        cancelPending(false);
    }
    hideAlert();
    hidePreview();
    hideSuccess();
    const body = new FormData();
    body.append('file', file);
    showUploading(true);
    ajax(API, {method: 'POST', body})
            .then(preview => {
                pendingId = preview.id;
                renderPreview(preview);
            })
            .catch(error => {
                showAlert(`Не удалось загрузить файл: ${errorMessage(error)}`);
                eFile.value = '';
            })
            .finally(() => {
                showUploading(false);
            });
}

function addToLibrary() {
    if (!pendingId) {
        return;
    }
    hideAlert();
    showAdding(true);
    ajax(`${API}/commit`, {
        method: 'POST',
        body: {id: pendingId, folder: eFolder.value.trim()}
    })
            .then(result => {
                pendingId = null;
                hidePreview();
                eFile.value = '';
                eFolder.value = '';
                const titles = result.books.map(book => book.title)
                        .join(', ');
                const folder = result.folder ? ` Подпапка: ${result.folder}.` : '';
                eSuccessMessage.textContent = `Добавлено книг: ${result.books.length}${titles ? ` (${titles})` : ''}.${folder}`;
                eSuccess.classList.remove('d-none');
                loadFolders();
            })
            .catch(error => {
                showAlert(`Не удалось добавить книгу: ${errorMessage(error)}`);
            })
            .finally(() => {
                showAdding(false);
            });
}

function loadFolders() {
    ajax(`${API}/folders`)
            .then(folders => {
                eFolders.innerHTML = folders
                        .map(folder => `<option value="${escapeHtml(folder)}"></option>`)
                        .join('');
            })
            .catch(() => {
                // подсказка не критична
            });
}

function reset() {
    cancelPending();
    hideAlert();
    hideSuccess();
    eFile.focus();
    window.scrollTo({top: 0, behavior: 'smooth'});
}

function init() {
    eFile = document.getElementById('file');
    eUploading = document.getElementById('uploading');
    eAlert = document.getElementById('alert');
    ePreview = document.getElementById('preview');
    eFileName = document.getElementById('file-name');
    eBookType = document.getElementById('book-type');
    eBookTitle = document.getElementById('book-title');
    eBookAuthor = document.getElementById('book-author');
    eBookSequence = document.getElementById('book-sequence');
    eSequenceLabel = document.getElementById('sequence-label');
    eBookSize = document.getElementById('book-size');
    eArchiveLabel = document.getElementById('archive-label');
    eArchiveCount = document.getElementById('archive-count');
    eSimilar = document.getElementById('similar');
    eFolder = document.getElementById('folder');
    eFolders = document.getElementById('folders');
    eAdd = document.getElementById('add');
    eCancel = document.getElementById('cancel');
    eSuccess = document.getElementById('success');
    eSuccessMessage = document.getElementById('success-message');
    eNext = document.getElementById('next');

    eFile.addEventListener('change', () => uploadFile(eFile.files[0]));
    eAdd.addEventListener('click', addToLibrary);
    eCancel.addEventListener('click', () => reset());
    eNext.addEventListener('click', () => reset());

    loadFolders();
}

document.addEventListener("DOMContentLoaded", init);
