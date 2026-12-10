"""RDSを作成する前に実行できる無料の単体テスト。"""
import unittest
from datetime import timedelta
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from validators import validate_reservation


class ReservationValidationTests(unittest.TestCase):
    def setUp(self):
        self.valid = {
            "room_id": "A",
            "start_at_local": "2026-11-23T10:00",
            "customer_name": "テスト利用者",
        }

    def test_valid_reservation_uses_japan_time(self):
        room, start, name = validate_reservation(self.valid)
        self.assertEqual(room, "A")
        self.assertEqual(name, "テスト利用者")
        self.assertEqual(start.utcoffset(), timedelta(hours=9))

    def test_room_must_be_a_or_b(self):
        with self.assertRaises(ValueError):
            validate_reservation({**self.valid, "room_id": "C"})

    def test_start_must_be_on_the_hour(self):
        with self.assertRaises(ValueError):
            validate_reservation({**self.valid, "start_at_local": "2026-11-23T10:30"})

    def test_reject_empty_name(self):
        with self.assertRaises(ValueError):
            validate_reservation({**self.valid, "customer_name": "   "})

    def test_reject_unstructured_json(self):
        with self.assertRaises(ValueError):
            validate_reservation(None)

    def test_reject_bad_date(self):
        with self.assertRaises(ValueError):
            validate_reservation({**self.valid, "start_at_local": "2026-02-30T10:00"})


if __name__ == "__main__":
    unittest.main()
