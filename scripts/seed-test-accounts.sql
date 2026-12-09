-- Local development accounts. Run after the application has initialized the schema.
-- Both accounts use the same test-only password: FoodSaveTest2026!
-- The customer has 500 points and 10 completed orders (SILVER reputation).
-- The business profile is APPROVED so it can publish test listings.

BEGIN;

INSERT INTO users (
    id, username, phone_number, email, password, role, city,
    verification_status, email_verified, fs_id, food_points,
    total_orders, completed_orders, no_show_count, blocked
) VALUES (
    'f00d0000-0000-4000-8000-000000000001',
    'Тестовый покупатель',
    '+77000000001',
    'demo.customer@foodsave.test',
    '$2a$10$bxIKhtw1mn5t1GgkZthNuOHIv35j9pNNQdb7O9cQiQ1M9oeRzhEcO',
    'CUSTOMER',
    'ALMATY',
    'VERIFIED',
    TRUE,
    'f00d0000-0000-4000-8000-000000000101',
    500,
    10,
    10,
    0,
    FALSE
)
ON CONFLICT (email) DO UPDATE SET
    username = EXCLUDED.username,
    phone_number = EXCLUDED.phone_number,
    password = EXCLUDED.password,
    role = EXCLUDED.role,
    city = EXCLUDED.city,
    verification_status = EXCLUDED.verification_status,
    email_verified = EXCLUDED.email_verified,
    fs_id = EXCLUDED.fs_id,
    food_points = EXCLUDED.food_points,
    total_orders = EXCLUDED.total_orders,
    completed_orders = EXCLUDED.completed_orders,
    no_show_count = EXCLUDED.no_show_count,
    blocked = EXCLUDED.blocked,
    blocked_reason = NULL,
    booking_blocked_until = NULL;

INSERT INTO users (
    id, username, phone_number, email, password, role, city,
    verification_status, email_verified, fs_id, food_points,
    total_orders, completed_orders, no_show_count, blocked
) VALUES (
    'f00d0000-0000-4000-8000-000000000002',
    'Тестовый бизнес',
    '+77000000002',
    'demo.business@foodsave.test',
    '$2a$10$bxIKhtw1mn5t1GgkZthNuOHIv35j9pNNQdb7O9cQiQ1M9oeRzhEcO',
    'BUSINESS',
    'ALMATY',
    'VERIFIED',
    TRUE,
    'f00d0000-0000-4000-8000-000000000102',
    0,
    0,
    0,
    0,
    FALSE
)
ON CONFLICT (email) DO UPDATE SET
    username = EXCLUDED.username,
    phone_number = EXCLUDED.phone_number,
    password = EXCLUDED.password,
    role = EXCLUDED.role,
    city = EXCLUDED.city,
    verification_status = EXCLUDED.verification_status,
    email_verified = EXCLUDED.email_verified,
    fs_id = EXCLUDED.fs_id,
    food_points = EXCLUDED.food_points,
    total_orders = EXCLUDED.total_orders,
    completed_orders = EXCLUDED.completed_orders,
    no_show_count = EXCLUDED.no_show_count,
    blocked = EXCLUDED.blocked,
    blocked_reason = NULL,
    booking_blocked_until = NULL;

INSERT INTO business_profiles (
    id, user_id, business_name, description, address, latitude, longitude,
    business_type, contact_phone, status, submitted_at, reviewed_at
)
SELECT
    'f00d0000-0000-4000-8000-000000000201',
    u.id,
    'FoodSave Test Cafe',
    'Локальный профиль для тестирования бизнес-сценариев.',
    'проспект Абая, Алматы',
    43.238949,
    76.889709,
    'CAFE',
    '+77000000002',
    'APPROVED',
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM users u
WHERE u.email = 'demo.business@foodsave.test'
ON CONFLICT (user_id) DO UPDATE SET
    business_name = EXCLUDED.business_name,
    description = EXCLUDED.description,
    address = EXCLUDED.address,
    latitude = EXCLUDED.latitude,
    longitude = EXCLUDED.longitude,
    business_type = EXCLUDED.business_type,
    contact_phone = EXCLUDED.contact_phone,
    status = EXCLUDED.status,
    rejection_reason = NULL,
    submitted_at = EXCLUDED.submitted_at,
    reviewed_at = EXCLUDED.reviewed_at;

COMMIT;
