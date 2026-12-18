"""
Модульные тесты процедурной версии (src/main.py) — те же контрольные примеры, что в
Java-версии (src/java/src/test/java/expertsupport/algo/AlgorithmsTest.java).

Запуск из корня репозитория:
    python -m unittest discover -s src -p "test_*.py" -v
"""
import unittest

from main import assign_best_expert, create_incident, prioritize_incidents_queue


def expert(user_id, skills, rating, is_active=True):
    return {"user_id": user_id, "full_name": f"Эксперт {user_id}", "role": "expert",
            "skills": skills, "rating": rating, "is_active": is_active}


SEED_EXPERTS = [
    expert(101, ["компрессоры", "высокое_давление"], 5.0),
    expert(102, ["электроника", "автоматика", "датчики"], 4.8),
    expert(103, ["механика", "электродвигатели"], 4.5, is_active=False),
]


class AssignBestExpertTest(unittest.TestCase):
    """Алгоритм 1: правило подбора эксперта."""

    def test_k1_no_matching_skill(self):
        """К-1 (Java U-13): нужен навык B, единственный активный эксперт имеет навык A и
        рейтинг 4 -> эксперт не найден (score = 4 < 100, рейтинг не заменяет навык)."""
        best, score = assign_best_expert(["B"], [expert(1, ["A"], 4.0)])
        self.assertIsNone(best)
        self.assertEqual(score, 0)

    def test_known_data(self):
        """U-04: инцидент 1001 -> эксперт 101, score 205.0."""
        best, score = assign_best_expert(["компрессоры", "высокое_давление"], SEED_EXPERTS)
        self.assertEqual(best["user_id"], 101)
        self.assertEqual(score, 205.0)

    def test_inactive_expert_skipped(self):
        """U-05: навыки есть только у неактивного эксперта -> эксперт не найден."""
        best, _ = assign_best_expert(["механика", "электродвигатели"], SEED_EXPERTS)
        self.assertIsNone(best)

    def test_boundary_score_100(self):
        """U-06: одно совпадение при рейтинге 0 (score = 100) ещё допустимо."""
        best, score = assign_best_expert(["компрессоры"], [expert(1, ["компрессоры"], 0.0)])
        self.assertEqual(best["user_id"], 1)
        self.assertEqual(score, 100.0)

    def test_rating_breaks_tie(self):
        """U-07: при равном числе совпадений побеждает больший рейтинг."""
        best, _ = assign_best_expert(["датчики"], [expert(1, ["датчики"], 4.1),
                                                   expert(2, ["датчики"], 4.9)])
        self.assertEqual(best["user_id"], 2)


class PrioritizeQueueTest(unittest.TestCase):
    """Алгоритм 2: сортировка очереди слиянием."""

    @staticmethod
    def incident(incident_id, priority):
        return create_incident(incident_id, 501, 201, "t", "d", "c", ["компрессоры"], priority)

    def ids(self, queue):
        return [i["incident_id"] for i in queue]

    def test_known_data(self):
        """U-01: очередь seed.sql -> 1003, 1001, 1002, 1004."""
        q = [self.incident(1001, "high"), self.incident(1002, "medium"),
             self.incident(1003, "critical"), self.incident(1004, "low")]
        self.assertEqual(self.ids(prioritize_incidents_queue(q)), [1003, 1001, 1002, 1004])

    def test_stable(self):
        """U-02: при равном весе сохраняется порядок поступления."""
        q = [self.incident(1, "high"), self.incident(2, "low"),
             self.incident(3, "high"), self.incident(4, "high")]
        self.assertEqual(self.ids(prioritize_incidents_queue(q)), [1, 3, 4, 2])

    def test_empty_and_single(self):
        """U-03: пустая очередь и очередь из одного элемента."""
        self.assertEqual(prioritize_incidents_queue([]), [])
        self.assertEqual(self.ids(prioritize_incidents_queue([self.incident(7, "low")])), [7])


if __name__ == "__main__":
    unittest.main()
