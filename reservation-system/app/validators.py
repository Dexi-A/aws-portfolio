"""予約入力を検証する。日時は日本時間の1時間単位。"""
from datetime import datetime
from zoneinfo import ZoneInfo

JST = ZoneInfo("Asia/Tokyo")
ROOMS = {"A", "B"}


def validate_reservation(data):
    """(room_id, start_at_aware, customer_name) を返す。"""
    if not isinstance(data, dict):
        raise ValueError("JSON形式で入力してください。")

    room_id = data.get("room_id")
    if room_id not in ROOMS:
        raise ValueError("会議室はAまたはBを指定してください。")

    name = data.get("customer_name")
    if not isinstance(name, str) or not name.strip() or len(name.strip()) > 60:
        raise ValueError("予約名は1〜60文字で入力してください。")

    date_text = data.get("start_at_local")
    if not isinstance(date_text, str):
        raise ValueError("日時は YYYY-MM-DDTHH:00 形式で入力してください。")
    try:
        start = datetime.strptime(date_text, "%Y-%m-%dT%H:%M")
    except ValueError as exc:
        raise ValueError("日時の形式が正しくありません。") from exc
    if start.strftime("%Y-%m-%dT%H:%M") != date_text or start.minute != 0:
        raise ValueError("予約開始時刻は毎時00分を指定してください。")

    return room_id, start.replace(tzinfo=JST), name.strip()
