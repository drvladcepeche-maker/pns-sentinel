import json, tempfile, unittest
from pathlib import Path
from sentinel_research import correlate, redact

class ResearchTests(unittest.TestCase):
    def test_redacts_bearer_and_token(self):
        raw=b'Authorization: Bearer abcdefghijklmnop token=secretvalue'
        out=redact(raw)
        self.assertNotIn(b'abcdefghijklmnop',out)
        self.assertNotIn(b'secretvalue',out)
        self.assertIn(b'[REDACTED]',out)
    def test_correlates_same_task_in_time_window(self):
        events=[
            {"timestamp":100.0,"channel":"visual","task_id":"t1","state":"map"},
            {"timestamp":102.0,"channel":"network","task_id":"t1","command":"candidate"},
            {"timestamp":103.0,"channel":"apk","task_id":"t2","symbol":"unrelated"},
        ]
        links=correlate(events)
        self.assertEqual(len(links),2)
        self.assertTrue(all(x["confidence"]=="temporal_candidate_only" for x in links))
    def test_does_not_link_different_tasks(self):
        events=[{"timestamp":1,"channel":"visual","task_id":"a"},{"timestamp":2,"channel":"network","task_id":"b"}]
        self.assertEqual(correlate(events),[])

if __name__=="__main__": unittest.main()
