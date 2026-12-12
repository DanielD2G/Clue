import json
from pathlib import Path
import tempfile
import unittest

from analyze_vbc2 import analyze


class TestReceiver(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.root = Path(d.name)
        self.put("session.json", json.dumps({"frames": 2, "transport": "adb"}))
        self.put("client.txt", "surface=3040x1904\nfrontBufferState=active swaps=1\nactiveHz=165.0\n"
                               "presented=2\ncomplete swaps=1 timeouts=0\n")
        self.put("sender.txt", "frames=2 seconds=0.01 host=abc device=abc")
        self.put("clocks.csv", "phase,hostSend,deviceReceive,deviceSend,hostReceive\n" +
                 "0,0,1001000,1001000,2000\n"*40 +
                 "1,16000000,17001000,17001000,16002000\n"*40)
        self.trace = ("index,kind,bytes,start,prepared,encoded,sent,received,decoded,submitted,completed,acked\n"
                      "0,5,100000,50000,100000,200000,300000,2000000,3000000,3500000,4000000,5000000\n"
                      "1,3,100000,6500000,6600000,6700000,6800000,8000000,8900000,9200000,9400000,9700000\n")
        self.put("frames.csv", self.trace)

    def put(self, name, value):
        (self.root / name).write_text(value)

    def test_clock_and_threshold(self):
        result = analyze(self.root)
        self.assertEqual(result["stages_ms"]["sample_to_gpu_est"]["max"], 2.95)
        self.assertEqual(result["decode_sub_ms"], 1)
        self.assertFalse(result["surface"]["stable"])

    def test_missing_or_invalid(self):
        for bad in [self.trace.replace("1,3,", "2,3,"), self.trace.replace("8900000", "1000000"),
                    self.trace.replace("0,5,", "0,3,"), self.trace.splitlines()[0]]:
            self.put("frames.csv", bad)
            with self.assertRaises(ValueError):
                analyze(self.root)
        self.put("frames.csv", self.trace)
        self.put("sender.txt", "frames=2 seconds=0.01 host=abc device=def")
        with self.assertRaises(ValueError):
            analyze(self.root)

    def test_overlay_requires_evidence(self):
        sample = ("sample=0\n  Vbc2Activity](BLAST)#77\n  buffer=42 frame=1\n"
                  "  Vbc2Activity](BLAST)#77\n   | DEVICE |\n")
        self.put("overlay.txt", sample*2)
        self.put("timeline.csv", "0,64,0\n1000,64,1\n")
        self.assertFalse(analyze(self.root)["surface"]["stable"])
        self.put("timeline.csv", "0,64,0\n1000,64,0\n")
        self.assertTrue(analyze(self.root)["surface"]["stable"])
        self.put("overlay.txt", sample+sample.replace("frame=1", "frame=2"))
        self.assertFalse(analyze(self.root)["surface"]["stable"])


if __name__ == "__main__":
    unittest.main()
