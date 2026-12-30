CREATE TABLE platform_employee_profiles (
    platform_user_id BIGINT PRIMARY KEY,

    employee_code VARCHAR(40) NOT NULL,
    department VARCHAR(100) NOT NULL,
    designation VARCHAR(100) NOT NULL,
    manager_name VARCHAR(200),
    joining_date DATE NOT NULL,
    employment_type VARCHAR(30) NOT NULL,
    work_location VARCHAR(150) NOT NULL,

    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_platform_employee_profiles_user
        FOREIGN KEY (platform_user_id)
            REFERENCES platform_users(id)
            ON DELETE CASCADE,

    CONSTRAINT chk_platform_employee_profiles_employment_type
        CHECK (employment_type IN ('FULL_TIME', 'PART_TIME', 'CONTRACT', 'INTERN'))
);

-- Employee codes identify a person regardless of letter case.
CREATE UNIQUE INDEX uk_platform_employee_profiles_employee_code
    ON platform_employee_profiles (UPPER(employee_code));
