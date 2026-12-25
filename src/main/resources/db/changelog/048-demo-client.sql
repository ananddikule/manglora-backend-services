--liquibase formatted sql

--changeset manglora:051-demo-client context:omerga-demo
INSERT INTO app_users (id, full_name, username, email, mobile, password_hash, role, active)
SELECT 'a2163488-c8d2-4234-87ff-5d095cec7117', 'Demo Client', 'demo.client',
       'demo.client@example.invalid', '+12025550142',
       '$2y$12$Dqxqsx9irgjUsIOzdCJS8uC0ZGEVbkzgOxbUupDUZoNAOunBXUfRK', 'APP_USER', TRUE
WHERE NOT EXISTS (
    SELECT 1 FROM app_users
    WHERE username = 'demo.client' OR email = 'demo.client@example.invalid'
       OR mobile = '+12025550142' OR id = 'a2163488-c8d2-4234-87ff-5d095cec7117'
);
