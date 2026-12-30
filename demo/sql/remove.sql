-- Removes only the two demo schools (ids 9001 and 9002), so the data can be loaded again.
\if :{?demo_loader}
\else
  \warn 'These files only run through demo/demo-schools.sh, against a local database.'
  \quit
\endif
\ir common.sql

CREATE TEMP TABLE demo_tables ON COMMIT DROP AS
SELECT c.oid::regclass AS name,
       EXISTS (SELECT 1 FROM pg_trigger t WHERE t.tgrelid = c.oid AND NOT t.tgisinternal) AS guarded
FROM pg_class c JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'organization_id' AND NOT a.attisdropped
WHERE c.relnamespace = 'public'::regnamespace AND c.relkind = 'r';

DO $$
DECLARE item record; left_over int; attempt int; owner_table text; column_name text;
BEGIN
    -- History tables refuse deletes. That protection is lifted only inside this
    -- transaction and only the demo schools' rows are touched.
    FOR item IN SELECT * FROM demo_tables WHERE guarded LOOP
        EXECUTE format('ALTER TABLE %s DISABLE TRIGGER USER', item.name);
    END LOOP;

    IF to_regclass('public.organizations') IS NOT NULL THEN
        FOR owner_table, column_name IN
            SELECT c.conrelid::regclass::text, a.attname FROM pg_constraint c
            JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
            WHERE c.contype = 'f' AND c.confrelid = 'users'::regclass AND cardinality(c.conkey) = 1
              AND c.conrelid::regclass NOT IN (SELECT name FROM demo_tables)
        LOOP
            EXECUTE format('DELETE FROM %s WHERE %I IN (SELECT id FROM users WHERE organization_id IN (9001,9002))',
                           owner_table, column_name);
        END LOOP;
    END IF;

    FOR attempt IN 1..12 LOOP
        left_over := 0;
        FOR item IN SELECT * FROM demo_tables LOOP
            BEGIN
                EXECUTE format('DELETE FROM %s WHERE organization_id IN (9001,9002)', item.name);
            EXCEPTION WHEN foreign_key_violation THEN
                left_over := left_over + 1;
            END;
        END LOOP;
        EXIT WHEN left_over = 0;
    END LOOP;
    IF left_over > 0 THEN RAISE EXCEPTION 'Some demo rows are still in use; nothing was removed'; END IF;

    IF to_regclass('public.organizations') IS NOT NULL THEN
        DELETE FROM organizations WHERE id IN (9001,9002);
    END IF;
    IF to_regclass('public.schools') IS NOT NULL THEN
        DELETE FROM school_provisioning WHERE school_id IN (9001,9002);
        DELETE FROM schools WHERE id IN (9001,9002);
    END IF;

    FOR item IN SELECT * FROM demo_tables WHERE guarded LOOP
        EXECUTE format('ALTER TABLE %s ENABLE TRIGGER USER', item.name);
    END LOOP;
END $$;
COMMIT;
