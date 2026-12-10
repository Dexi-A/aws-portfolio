"""会議室予約管理アプリ。EC2上では Gunicorn の app:app で起動。"""
import os

import psycopg
from psycopg.rows import dict_row
from flask import Flask, jsonify, render_template, request

from validators import JST, validate_reservation


app = Flask(__name__)


def connect_db():
    """DB接続値は環境変数から取得。ソースに秘密情報を保存しない。"""
    keys = ("DB_HOST", "DB_NAME", "DB_USER", "DB_PASSWORD")
    if any(not os.getenv(key) for key in keys):
        raise RuntimeError("DB環境変数が未設定です。")
    return psycopg.connect(
        host=os.environ["DB_HOST"],
        port=int(os.getenv("DB_PORT", "5432")),
        dbname=os.environ["DB_NAME"],
        user=os.environ["DB_USER"],
        password=os.environ["DB_PASSWORD"],
        connect_timeout=5,
        row_factory=dict_row,
        options="-c statement_timeout=5000",
    )


def as_json(row):
    return {
        "id": row["id"],
        "room_id": row["room_id"],
        "start_at_local": row["start_at"].astimezone(JST).strftime("%Y-%m-%dT%H:%M"),
        "customer_name": row["customer_name"],
        "status": row["status"],
    }


def db_unavailable(exc):
    # 接続情報（パスワード等）をAPIやログに出力しない。
    app.logger.warning("DB操作失敗: %s", type(exc).__name__)
    return jsonify({"error": "データベースに接続できません。"}), 503


@app.get("/")
def index():
    return render_template("index.html")


@app.get("/health")
def health():
    # ALBはアプリプロセスの生存を確認。DBの状態は/readyで確認する。
    return jsonify({"status": "ok"}), 200


@app.get("/ready")
def ready():
    try:
        with connect_db() as conn:
            conn.execute("SELECT 1")
        return jsonify({"status": "ready"}), 200
    except (psycopg.Error, RuntimeError, ValueError) as exc:
        return db_unavailable(exc)


@app.get("/reservations")
def list_reservations():
    try:
        with connect_db() as conn:
            rows = conn.execute(
                """SELECT id, room_id, start_at, customer_name, status
                   FROM reservations ORDER BY start_at, id LIMIT 500"""
            ).fetchall()
        return jsonify([as_json(row) for row in rows]), 200
    except (psycopg.Error, RuntimeError, ValueError) as exc:
        return db_unavailable(exc)


@app.post("/reservations")
def create_reservation():
    try:
        room, start, name = validate_reservation(request.get_json(silent=True))
    except ValueError as exc:
        return jsonify({"error": str(exc)}), 400
    try:
        with connect_db() as conn:
            row = conn.execute(
                """INSERT INTO reservations (room_id, start_at, customer_name)
                   VALUES (%s, %s, %s)
                   RETURNING id, room_id, start_at, customer_name, status""",
                (room, start, name),
            ).fetchone()
        return jsonify(as_json(row)), 201
    except psycopg.errors.UniqueViolation:
        return jsonify({"error": "その会議室・時間はすでに予約されています。"}), 409
    except (psycopg.Error, RuntimeError, ValueError) as exc:
        return db_unavailable(exc)


@app.patch("/reservations/<int:reservation_id>")
def edit_reservation(reservation_id):
    try:
        room, start, name = validate_reservation(request.get_json(silent=True))
    except ValueError as exc:
        return jsonify({"error": str(exc)}), 400
    try:
        with connect_db() as conn:
            row = conn.execute(
                """UPDATE reservations SET room_id = %s, start_at = %s,
                          customer_name = %s, updated_at = NOW()
                   WHERE id = %s AND status = 'confirmed'
                   RETURNING id, room_id, start_at, customer_name, status""",
                (room, start, name, reservation_id),
            ).fetchone()
        if row is None:
            return jsonify({"error": "予約が存在しないかキャンセル済みです。"}), 404
        return jsonify(as_json(row)), 200
    except psycopg.errors.UniqueViolation:
        return jsonify({"error": "その会議室・時間はすでに予約されています。"}), 409
    except (psycopg.Error, RuntimeError, ValueError) as exc:
        return db_unavailable(exc)


@app.post("/reservations/<int:reservation_id>/cancel")
def cancel_reservation(reservation_id):
    try:
        with connect_db() as conn:
            row = conn.execute(
                """UPDATE reservations SET status = 'cancelled', updated_at = NOW()
                   WHERE id = %s AND status = 'confirmed'
                   RETURNING id, room_id, start_at, customer_name, status""",
                (reservation_id,),
            ).fetchone()
        if row is None:
            return jsonify({"error": "予約が存在しないかキャンセル済みです。"}), 404
        return jsonify(as_json(row)), 200
    except (psycopg.Error, RuntimeError, ValueError) as exc:
        return db_unavailable(exc)


if __name__ == "__main__":
    # ローカル開発専用。EC2はGunicornで起動する。
    app.run(host="127.0.0.1", port=5000, debug=False)
