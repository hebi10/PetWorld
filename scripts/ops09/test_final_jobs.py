import unittest
from internal_release_pipeline import FINAL_QA_JOBS, validate_final_jobs, verify_final_run


class RequiredDeviceJobs(unittest.TestCase):
    def setUp(self):
        self.jobs = [dict(name=name, status="completed", conclusion="success")
                     for name in FINAL_QA_JOBS]

    def test_complete(self):
        self.assertEqual(len(FINAL_QA_JOBS), 14)
        validate_final_jobs(self.jobs)

    def test_cannot_replace_or_skip_one_job(self):
        for job in self.jobs:
            for change in ({"conclusion": "skipped"}, {"name": "substitute"}, {"status": "queued"}):
                with self.subTest(name=job["name"], change=change), self.assertRaises(RuntimeError) as e:
                    validate_final_jobs([{**j, **change} if j is job else j for j in self.jobs])
                self.assertIn(job["name"], str(e.exception))

    def test_manual_signing_rejects_partial_response(self):
        run = dict(id=1, head_sha="a", head_branch="main", event="workflow_dispatch",
                   path=".github/workflows/final-device-qa.yml", status="completed", conclusion="success")
        with self.assertRaisesRegex(RuntimeError, "Incomplete"):
            verify_final_run(run, lambda _: dict(jobs=self.jobs, total_count=101), "owner/name", "a")
