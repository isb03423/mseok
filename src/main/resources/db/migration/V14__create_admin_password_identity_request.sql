CREATE TABLE admin_password_identity_request (
    auth_request_id VARCHAR(36) PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);
