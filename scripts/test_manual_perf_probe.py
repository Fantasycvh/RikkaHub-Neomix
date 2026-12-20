import unittest

import manual_perf_probe as probe


SAMPLE_GFXINFO = """
Total frames rendered: 120
Janky frames: 6 (5.00%)
Janky frames (legacy): 4 (3.33%)
50th percentile: 7ms
90th percentile: 12ms
95th percentile: 16ms
99th percentile: 24ms
Number Missed Vsync: 2
Number Slow UI thread: 3
Number Slow bitmap uploads: 0
Number Slow issue draw commands: 1
Number Frame deadline missed: 5
50th gpu percentile: 5ms
90th gpu percentile: 9ms
95th gpu percentile: 11ms
99th gpu percentile: 15ms
---PROFILEDATA---
Flags,FrameTimelineVsyncId,IntendedVsync,Vsync,InputEventId,HandleInputStart,AnimationStart,PerformTraversalsStart,DrawStart,FrameDeadline,FrameStartTime,FrameInterval,WorkloadTarget,SyncQueued,SyncStart,IssueDrawCommandsStart,SwapBuffers,FrameCompleted,DequeueBufferDuration,QueueBufferDuration,GpuCompleted,SwapBuffersCompleted,DisplayPresentTime,CommandSubmissionCompleted,
0,1,1000000000,1000000000,0,1000500000,1001000000,1002000000,1003000000,1016600000,1000100000,16600000,16600000,1004000000,1005000000,1006000000,1008000000,1010000000,0,0,1009500000,1008100000,0,1008200000,
0,2,2000000000,2000000000,0,2000500000,2001000000,2002000000,2004000000,2016600000,2000100000,16600000,16600000,2006000000,2009000000,2010000000,2014000000,2020000000,0,0,2018000000,2014100000,0,2014200000,
---PROFILEDATA---
"""

SAMPLE_MEMINFO = """
        TOTAL PSS:   131,072      TOTAL RSS:   245,000
"""


class ManualPerfProbeTest(unittest.TestCase):
    def test_parse_gfx_summary(self):
        summary = probe.parse_gfx_summary(SAMPLE_GFXINFO)
        self.assertEqual(summary["total_frames"], "120")
        self.assertEqual(summary["janky_new"], "6 (5.00%)")
        self.assertEqual(summary["p50"], "7ms")
        self.assertEqual(summary["p90"], "12ms")
        self.assertEqual(summary["p99"], "24ms")
        self.assertEqual(summary["gpu_p95"], "11ms")

    def test_parse_profiledata(self):
        data = probe.parse_profiledata(SAMPLE_GFXINFO)
        self.assertIsNotNone(data)
        self.assertEqual(data["frames"], 2)
        self.assertEqual(data["ui_ms"]["p50"], 6.0)
        self.assertEqual(data["rt_ms"]["p50"], 3.0)
        self.assertEqual(data["gpu_ms"]["p50"], 5.75)
        self.assertEqual(data["total_ms"]["p50"], 15.0)

    def test_get_pss_mb(self):
        self.assertEqual(probe.get_pss_mb(SAMPLE_MEMINFO), 128.0)
        self.assertIsNone(probe.get_pss_mb("no total here"))


if __name__ == "__main__":
    unittest.main()
