CREATE TABLE library_settings (
    organization_id BIGINT PRIMARY KEY REFERENCES schools(id),
    loan_days INTEGER NOT NULL DEFAULT 14 CHECK (loan_days BETWEEN 1 AND 365),
    max_loans INTEGER NOT NULL DEFAULT 3 CHECK (max_loans BETWEEN 1 AND 50),
    max_renewals INTEGER NOT NULL DEFAULT 1 CHECK (max_renewals BETWEEN 0 AND 20),
    fine_per_day NUMERIC(8,2) NOT NULL DEFAULT 0 CHECK (fine_per_day >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE library_books (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    title VARCHAR(255) NOT NULL CHECK (BTRIM(title) <> ''),
    author VARCHAR(255) NOT NULL CHECK (BTRIM(author) <> ''),
    isbn VARCHAR(20),
    category VARCHAR(80),
    shelf VARCHAR(40),
    copies INTEGER NOT NULL CHECK (copies >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id)
);
CREATE UNIQUE INDEX uk_library_books_isbn ON library_books(organization_id, isbn) WHERE isbn IS NOT NULL;
CREATE INDEX idx_library_books_title ON library_books(organization_id, LOWER(title));

CREATE TABLE library_loans (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    borrower_user_id BIGINT NOT NULL CHECK (borrower_user_id > 0),
    borrower_name VARCHAR(255) NOT NULL,
    issued_on DATE NOT NULL,
    due_on DATE NOT NULL,
    returned_on DATE,
    renewals INTEGER NOT NULL DEFAULT 0 CHECK (renewals >= 0),
    fine_per_day NUMERIC(8,2) NOT NULL CHECK (fine_per_day >= 0),
    fine_amount NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (fine_amount >= 0),
    fine_settled_as VARCHAR(8) CHECK (fine_settled_as IN ('PAID','WAIVED')),
    version BIGINT NOT NULL DEFAULT 0,
    issued_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (book_id, organization_id) REFERENCES library_books(id, organization_id),
    CHECK (due_on >= issued_on),
    CHECK (returned_on IS NULL OR returned_on >= issued_on),
    CHECK (fine_settled_as IS NULL OR (returned_on IS NOT NULL AND fine_amount > 0))
);
CREATE UNIQUE INDEX uk_library_loans_open_copy
    ON library_loans(organization_id, book_id, borrower_user_id) WHERE returned_on IS NULL;
CREATE INDEX idx_library_loans_borrower ON library_loans(organization_id, borrower_user_id, id DESC);
CREATE INDEX idx_library_loans_open ON library_loans(organization_id, due_on) WHERE returned_on IS NULL;
