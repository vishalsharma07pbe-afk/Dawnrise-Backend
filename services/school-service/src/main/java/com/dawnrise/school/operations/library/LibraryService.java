package com.dawnrise.school.operations.library;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.library.LibraryDtos.*;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class LibraryService {
    private static final String MODULE = "LIBRARY";
    private static final SettingsView DEFAULTS = new SettingsView(14, 3, 1, new BigDecimal("0.00"), 0);
    private static final String BOOKS = """
            SELECT b.id,b.title,b.author,b.isbn,b.category,b.shelf,b.copies,
                   b.copies-(SELECT COUNT(*) FROM library_loans l WHERE l.organization_id=b.organization_id
                             AND l.book_id=b.id AND l.returned_on IS NULL) available,b.version
            FROM library_books b
            """;
    /** Open loans show the fine so far; returned loans show the fine fixed on return. */
    private static final String LOANS = """
            SELECT l.id,l.book_id,b.title,b.author,l.borrower_user_id,l.borrower_name,l.issued_on,l.due_on,l.returned_on,
                   l.renewals,(l.returned_on IS NULL AND l.due_on<:today) overdue,
                   CASE WHEN l.returned_on IS NULL THEN GREATEST(CAST(:today AS DATE)-l.due_on,0)*l.fine_per_day
                        ELSE l.fine_amount END fine,l.fine_settled_as,l.version
            FROM library_loans l JOIN library_books b ON b.id=l.book_id AND b.organization_id=l.organization_id
            WHERE l.organization_id=:org
            """;

    private final JdbcClient db;
    private final PeopleDirectory people;
    private final OperationsSupport support;

    public LibraryService(JdbcClient db, PeopleDirectory people, OperationsSupport support) {
        this.db = db;
        this.people = people;
        this.support = support;
    }

    public PageResponse<BookView> books(long org, String query, int page, int size) {
        String filter = """
                 WHERE b.organization_id=:org AND (:query='' OR POSITION(LOWER(:query) IN LOWER(b.title))>0
                   OR POSITION(LOWER(:query) IN LOWER(b.author))>0 OR POSITION(LOWER(:query) IN LOWER(COALESCE(b.category,'')))>0
                   OR (:isbn<>'' AND b.isbn=:isbn))
                """;
        String text = query.trim();
        String isbn = normalizeIsbn(text) == null ? "" : normalizeIsbn(text);
        long total = db.sql("SELECT COUNT(*) FROM library_books b" + filter).param("org", org).param("query", text)
                .param("isbn", isbn).query(Long.class).single();
        List<BookView> rows = db.sql(BOOKS + filter + " ORDER BY LOWER(b.title),b.id LIMIT :size OFFSET :offset")
                .param("org", org).param("query", text).param("isbn", isbn).param("size", size)
                .param("offset", (long) page * size).query(BookView.class).list();
        return OperationsSupport.page(rows, page, size, total);
    }

    @Transactional
    public BookView saveBook(OperationsActor actor, Long id, BookInput input) {
        long org = actor.organizationId();
        String isbn = normalizeIsbn(input.isbn());
        if (isbn != null && db.sql("SELECT EXISTS(SELECT 1 FROM library_books WHERE organization_id=:org AND isbn=:isbn AND id<>:id)")
                .param("org", org).param("isbn", isbn).param("id", id == null ? 0 : id).query(Boolean.class).single()) {
            throw new IllegalStateException("A book with this ISBN is already in the catalogue");
        }
        JdbcClient.StatementSpec statement;
        if (id == null) {
            statement = db.sql("""
                    INSERT INTO library_books(organization_id,title,author,isbn,category,shelf,copies)
                    VALUES(:org,:title,:author,:isbn,:category,:shelf,:copies) RETURNING id
                    """);
        } else {
            BookLock current = lockBook(org, id);
            if (input.expectedVersion() == null) {
                throw new IllegalArgumentException("The current version is required");
            }
            OperationsSupport.requireVersion(current.version(), input.expectedVersion());
            int issued = issuedCopies(org, id);
            if (input.copies() < issued) {
                throw new IllegalStateException(issued + " copies are on loan, so the total cannot be lower than that");
            }
            statement = db.sql("""
                    UPDATE library_books SET title=:title,author=:author,isbn=:isbn,category=:category,shelf=:shelf,
                        copies=:copies,version=version+1,updated_at=CURRENT_TIMESTAMP
                    WHERE organization_id=:org AND id=:id RETURNING id
                    """).param("id", id);
        }
        long saved = statement.param("org", org).param("title", input.title().trim()).param("author", input.author().trim())
                .param("isbn", isbn).param("category", clean(input.category())).param("shelf", clean(input.shelf()))
                .param("copies", input.copies()).query(Long.class).single();
        support.audit(actor, MODULE, "BOOK", saved, id == null ? "CREATED" : "UPDATED", input.title().trim());
        return db.sql(BOOKS + " WHERE b.organization_id=:org AND b.id=:id").param("org", org).param("id", saved)
                .query(BookView.class).single();
    }

    public PageResponse<LoanView> loans(long org, String state, String query, int page, int size) {
        String filter = """
                 AND (:query='' OR POSITION(LOWER(:query) IN LOWER(l.borrower_name))>0 OR POSITION(LOWER(:query) IN LOWER(b.title))>0)
                """ + switch (state) {
            case "OPEN" -> " AND l.returned_on IS NULL";
            case "OVERDUE" -> " AND l.returned_on IS NULL AND l.due_on<:today";
            case "FINES" -> " AND l.fine_amount>0 AND l.fine_settled_as IS NULL";
            case "RETURNED" -> " AND l.returned_on IS NOT NULL";
            default -> throw new IllegalArgumentException("Unknown loan filter");
        };
        LocalDate today = support.today(org);
        long total = db.sql("SELECT COUNT(*) FROM (" + LOANS + filter + ") v").param("org", org).param("today", today)
                .param("query", query.trim()).query(Long.class).single();
        List<LoanView> rows = db.sql(LOANS + filter + " ORDER BY l.returned_on DESC NULLS FIRST,l.due_on,l.id LIMIT :size OFFSET :offset")
                .param("org", org).param("today", today).param("query", query.trim()).param("size", size)
                .param("offset", (long) page * size).query(LoanView.class).list();
        return OperationsSupport.page(rows, page, size, total);
    }

    @Transactional
    public LoanView issue(OperationsActor actor, LoanInput input) {
        long org = actor.organizationId();
        PeopleDirectory.Person borrower = people.requireMember(org, input.borrowerUserId());
        SettingsView settings = settings(org);
        LocalDate today = support.today(org);
        // Serializes issues to one borrower, so two desks cannot both pass the limit check.
        db.sql("SELECT PG_ADVISORY_XACT_LOCK(HASHTEXTEXTENDED(:key,0))")
                .param("key", "library-borrower:" + org + ":" + borrower.userId()).query((rs, row) -> 0).list();
        BookLock book = lockBook(org, input.bookId());
        List<LocalDate> due = db.sql("""
                SELECT due_on FROM library_loans WHERE organization_id=:org AND borrower_user_id=:borrower AND returned_on IS NULL
                """).param("org", org).param("borrower", borrower.userId()).query(LocalDate.class).list();
        if (due.size() >= settings.maxLoans()) {
            throw new IllegalStateException(borrower.displayName() + " already has the maximum of " + settings.maxLoans() + " books");
        }
        if (due.stream().anyMatch(date -> date.isBefore(today))) {
            throw new IllegalStateException(borrower.displayName() + " has an overdue book to return first");
        }
        if (db.sql("""
                SELECT EXISTS(SELECT 1 FROM library_loans WHERE organization_id=:org AND book_id=:book
                  AND borrower_user_id=:borrower AND returned_on IS NULL)
                """).param("org", org).param("book", input.bookId()).param("borrower", borrower.userId())
                .query(Boolean.class).single()) {
            throw new IllegalStateException(borrower.displayName() + " already has a copy of this book");
        }
        if (issuedCopies(org, input.bookId()) >= book.copies()) {
            throw new IllegalStateException("No copies of this book are available");
        }
        long id = db.sql("""
                INSERT INTO library_loans(organization_id,book_id,borrower_user_id,borrower_name,issued_on,due_on,fine_per_day,issued_by_user_id)
                VALUES(:org,:book,:borrower,:name,:today,:due,:fine,:actor) RETURNING id
                """).param("org", org).param("book", input.bookId()).param("borrower", borrower.userId())
                .param("name", borrower.displayName()).param("today", today).param("due", today.plusDays(settings.loanDays()))
                .param("fine", settings.finePerDay()).param("actor", actor.userId()).query(Long.class).single();
        support.audit(actor, MODULE, "LOAN", id, "ISSUED", borrower.displayName());
        return loan(org, id, today);
    }

    @Transactional
    public LoanView returnBook(OperationsActor actor, long id, long expectedVersion) {
        long org = actor.organizationId();
        lockOpenLoan(org, id, expectedVersion);
        LocalDate today = support.today(org);
        db.sql("""
                UPDATE library_loans SET returned_on=:today,fine_amount=GREATEST(CAST(:today AS DATE)-due_on,0)*fine_per_day,
                    version=version+1,updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                """).param("today", today).param("org", org).param("id", id).update();
        LoanView loan = loan(org, id, today);
        support.audit(actor, MODULE, "LOAN", id, "RETURNED",
                loan.fine().signum() > 0 ? "Fine " + loan.fine().toPlainString() : null);
        return loan;
    }

    @Transactional
    public LoanView renew(OperationsActor actor, long id, long expectedVersion) {
        long org = actor.organizationId();
        LoanLock loan = lockOpenLoan(org, id, expectedVersion);
        SettingsView settings = settings(org);
        LocalDate today = support.today(org);
        if (loan.dueOn().isBefore(today)) {
            throw new IllegalStateException("An overdue book must be returned, not renewed");
        }
        if (loan.renewals() >= settings.maxRenewals()) {
            throw new IllegalStateException("This loan has already been renewed the maximum number of times");
        }
        db.sql("""
                UPDATE library_loans SET due_on=:due,renewals=renewals+1,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("due", today.plusDays(settings.loanDays())).param("org", org).param("id", id).update();
        support.audit(actor, MODULE, "LOAN", id, "RENEWED", null);
        return loan(org, id, today);
    }

    @Transactional
    public LoanView settleFine(OperationsActor actor, long id, FineInput input) {
        long org = actor.organizationId();
        int changed = db.sql("""
                UPDATE library_loans SET fine_settled_as=:settled,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id AND version=:version AND returned_on IS NOT NULL
                  AND fine_amount>0 AND fine_settled_as IS NULL
                """).param("settled", input.settledAs()).param("org", org).param("id", id)
                .param("version", input.expectedVersion()).update();
        if (changed == 0) {
            throw new IllegalStateException("This fine is not outstanding, or the loan has changed. Reload and try again.");
        }
        LoanView loan = loan(org, id, support.today(org));
        support.audit(actor, MODULE, "LOAN", id, "FINE_" + input.settledAs(), loan.fine().toPlainString());
        return loan;
    }

    public SettingsView settings(long org) {
        return db.sql("SELECT loan_days,max_loans,max_renewals,fine_per_day,version FROM library_settings WHERE organization_id=:org")
                .param("org", org).query(SettingsView.class).optional().orElse(DEFAULTS);
    }

    /** New settings apply to later loans and renewals. Existing loans keep the fine rate they started with. */
    @Transactional
    public SettingsView saveSettings(OperationsActor actor, SettingsInput input) {
        long org = actor.organizationId();
        int changed = db.sql("""
                INSERT INTO library_settings(organization_id,loan_days,max_loans,max_renewals,fine_per_day,version)
                SELECT :org,:days,:loans,:renewals,:fine,1 WHERE :version=0
                   OR EXISTS(SELECT 1 FROM library_settings WHERE organization_id=:org)
                ON CONFLICT(organization_id) DO UPDATE SET loan_days=EXCLUDED.loan_days,max_loans=EXCLUDED.max_loans,
                    max_renewals=EXCLUDED.max_renewals,fine_per_day=EXCLUDED.fine_per_day,
                    version=library_settings.version+1,updated_at=CURRENT_TIMESTAMP
                WHERE library_settings.version=:version
                """).param("org", org).param("days", input.loanDays()).param("loans", input.maxLoans())
                .param("renewals", input.maxRenewals()).param("fine", input.finePerDay())
                .param("version", input.expectedVersion()).update();
        OperationsSupport.requireVersion(changed, 1);
        support.audit(actor, MODULE, "SETTINGS", org, "UPDATED", null);
        return settings(org);
    }

    public Overview overview(long org) {
        LocalDate today = support.today(org);
        return db.sql("""
                SELECT b.titles,b.copies,l.issued,l.overdue,l.due_today,l.returned_today,l.unpaid_fines FROM
                  (SELECT COUNT(*) titles,COALESCE(SUM(copies),0) copies FROM library_books WHERE organization_id=:org) b,
                  (SELECT COUNT(*) FILTER(WHERE returned_on IS NULL) issued,
                          COUNT(*) FILTER(WHERE returned_on IS NULL AND due_on<:today) overdue,
                          COUNT(*) FILTER(WHERE returned_on IS NULL AND due_on=:today) due_today,
                          COUNT(*) FILTER(WHERE returned_on=:today) returned_today,
                          COALESCE(SUM(fine_amount) FILTER(WHERE fine_settled_as IS NULL),0) unpaid_fines
                   FROM library_loans WHERE organization_id=:org) l
                """).param("org", org).param("today", today).query(Overview.class).single();
    }

    public List<LoanView> memberLoans(OperationsActor actor, long member) {
        people.requireSelfOrGuardian(actor, member);
        return db.sql(LOANS + " AND l.borrower_user_id=:member ORDER BY l.returned_on DESC NULLS FIRST,l.due_on,l.id LIMIT 50")
                .param("org", actor.organizationId()).param("today", support.today(actor.organizationId()))
                .param("member", member).query(LoanView.class).list();
    }

    private LoanView loan(long org, long id, LocalDate today) {
        return db.sql(LOANS + " AND l.id=:id").param("org", org).param("today", today).param("id", id)
                .query(LoanView.class).single();
    }

    private BookLock lockBook(long org, long id) {
        return db.sql("SELECT copies,version FROM library_books WHERE organization_id=:org AND id=:id FOR UPDATE")
                .param("org", org).param("id", id).query(BookLock.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Book not found"));
    }

    private LoanLock lockOpenLoan(long org, long id, long expectedVersion) {
        LoanLock loan = db.sql("""
                SELECT due_on,returned_on,renewals,version FROM library_loans WHERE organization_id=:org AND id=:id FOR UPDATE
                """).param("org", org).param("id", id).query(LoanLock.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found"));
        OperationsSupport.requireVersion(loan.version(), expectedVersion);
        if (loan.returnedOn() != null) {
            throw new IllegalStateException("This book has already been returned");
        }
        return loan;
    }

    private int issuedCopies(long org, long book) {
        return db.sql("SELECT COUNT(*) FROM library_loans WHERE organization_id=:org AND book_id=:book AND returned_on IS NULL")
                .param("org", org).param("book", book).query(Integer.class).single();
    }

    private static String normalizeIsbn(String value) {
        return value == null ? null : clean(value.replaceAll("[ -]", "").toUpperCase());
    }

    record BookLock(int copies, long version) {}
    record LoanLock(LocalDate dueOn, LocalDate returnedOn, int renewals, long version) {}
}
