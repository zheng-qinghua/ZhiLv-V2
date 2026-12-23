import unittest

from pydantic import ValidationError
from app.llm import _build_prompt, _cache_key
from app.models import TripRequest


class PlanningStrategiesTest(unittest.TestCase):
    base = dict(destination="大理", departure="深圳", budget=3200,
                start_date="2027-02-01", end_date="2027-02-03")

    def test_strategy_changes_instructions_and_cache(self):
        default = TripRequest(**self.base)
        keys = {_cache_key(default)}
        self.assertNotIn("本次规划策略", _build_prompt(default, 3)[1])
        for strategy, text in [("rain", "室内"), ("save", "免费景点"),
                               ("family", "儿童"), ("relax", "午后")]:
            req = TripRequest(**self.base, strategy=strategy)
            self.assertIn(text, _build_prompt(req, 3)[1])
            keys.add(_cache_key(req))
        self.assertEqual(5, len(keys))

    def test_replan_keeps_notes_and_separates_routes(self):
        req = TripRequest(**self.base, strategy="rain", special_notes="不吃辣",
                          reference_route="第1天 大理古城")
        prompt = _build_prompt(req, 3)[1]
        for text in ["不吃辣", "大理古城", "室内", "上一版"]:
            self.assertIn(text, prompt)
        changed = req.model_copy(update={"reference_route": "第1天 洱海"})
        self.assertNotEqual(_cache_key(req), _cache_key(changed))
        with self.assertRaises(ValidationError):
            TripRequest(**self.base, strategy="unknown")
        with self.assertRaises(ValidationError):
            TripRequest(**self.base, reference_route="长" * 2401)
