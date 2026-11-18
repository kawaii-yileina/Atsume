import json
import unittest

from app.sse import format_sse


class SseFormatTest(unittest.TestCase):
    def test_done_is_json(self):
        text = format_sse("done", {"reply": "ok"})
        self.assertIn('data: {"reply": "ok"}', text)
        self.assertTrue(text.endswith("\n\n"))

    def test_multiline_delta_keeps_data_prefix(self):
        text = format_sse("delta", "第一行\n第二行")
        self.assertIn("data: 第一行\n", text)
        self.assertIn("data: 第二行\n", text)
        self.assertEqual(text.count("event: delta"), 1)


if __name__ == "__main__":
    unittest.main()
