-- STEP 07〜09でRDS for PostgreSQLに適用するスキーマ。
-- 日時はTIMESTAMPTZ（UTCの瞬間を保持）、ユーザー入出力は日本時間。
CREATE TABLE IF NOT EXISTS reservations (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    room_id VARCHAR(1) NOT NULL CHECK (room_id IN ('A', 'B')),
    start_at TIMESTAMPTZ NOT NULL,
    customer_name VARCHAR(60) NOT NULL CHECK (length(btrim(customer_name)) > 0),
    status VARCHAR(10) NOT NULL DEFAULT 'confirmed'
        CHECK (status IN ('confirmed', 'cancelled')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT start_at_hourly CHECK (
        EXTRACT(MINUTE FROM start_at AT TIME ZONE 'Asia/Tokyo') = 0
        AND EXTRACT(SECOND FROM start_at AT TIME ZONE 'Asia/Tokyo') = 0
    )
);

-- 確定予約だけを対象に「同じ会議室・同じ開始時刻」を禁止する。
-- キャンセルした枠は再予約可能。並列EC2からの同時登録でもDBが守る。
CREATE UNIQUE INDEX IF NOT EXISTS unique_confirmed_room_slot
    ON reservations (room_id, start_at)
    WHERE status = 'confirmed';
