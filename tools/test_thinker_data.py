#!/usr/bin/env python3
import gzip
import json
import os
import subprocess
import sys
import tempfile

# Import the tool module.
import importlib.util

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOL = os.path.join(ROOT, "tools", "thinker_data.py")
FIXTURE = os.path.join(ROOT, "tools", "fixtures", "interchange", "v2_envelope.json")


def load_tool():
  spec = importlib.util.spec_from_file_location("thinker_data", TOOL)
  mod = importlib.util.module_from_spec(spec)
  assert spec.loader is not None
  spec.loader.exec_module(mod)
  return mod


def main() -> int:
  mod = load_tool()
  with open(FIXTURE, "r", encoding="utf-8") as f:
    envelope = json.load(f)

  # 1) tables_from_interchange handles v2-style snapshot (legacy draft fields, no answerState).
  data = mod.tables_from_interchange(envelope)
  assert len(data["projects"]) == 1
  assert len(data["rounds"]) == 1
  assert len(data["questions"]) == 3
  assert len(data["answers"]) == 2

  by_id = {q["id"]: q for q in data["questions"]}
  assert by_id["qAnswered"]["answerId"] == "a2"
  assert by_id["qAnswered"]["draftText"] is None
  assert by_id["qDraft"]["draftText"] == "wip"
  assert by_id["qDraft"]["draftUpdatedAt"] == 3000
  assert by_id["qOpen"]["answerId"] is None
  assert by_id["qOpen"]["draftText"] is None

  # 2) load_interchange reads gzip-compressed .thinker.
  with tempfile.TemporaryDirectory() as td:
    thinker_path = os.path.join(td, "v2.thinker")
    with open(thinker_path, "wb") as f:
      f.write(gzip.compress(json.dumps(envelope).encode("utf-8")))
    data2 = mod.load_interchange(thinker_path)
    assert data2 == data

    # 3) CLI can convert .thinker -> extract JSON.
    out_json = os.path.join(td, "out.json")
    proc = subprocess.run([sys.executable, TOOL, "--from-thinker", thinker_path, "--out", out_json],
                          capture_output=True, text=True)
    assert proc.returncode == 0, proc.stdout + "\n" + proc.stderr
    exported = json.load(open(out_json))
    assert exported["tables"]["projects"][0]["id"] == "p1"
    assert len(exported["tables"]["questions"]) == 3

    # 4) CLI can convert DB-less extract JSON -> .thinker, and read it back.
    out_thinker = os.path.join(td, "out.thinker")
    proc = subprocess.run([sys.executable, TOOL, "--from-json", out_json, "--interchange", out_thinker],
                          capture_output=True, text=True)
    assert proc.returncode == 0, proc.stdout + "\n" + proc.stderr
    roundtrip = mod.load_interchange(out_thinker)
    assert len(roundtrip["projects"]) == 1
    assert roundtrip["projects"][0]["title"] == "Old"
    # Round-tripped answered question keeps selected answer.
    q = {x["id"]: x for x in roundtrip["questions"]}["qAnswered"]
    assert q["answerId"] == "a2"
    # Draft survives round trip through snapshot model.
    qd = {x["id"]: x for x in roundtrip["questions"]}["qDraft"]
    assert qd["draftText"] == "wip" or qd.get("answerState") == "Draft"

  print("ok")
  return 0


if __name__ == "__main__":
  raise SystemExit(main())
