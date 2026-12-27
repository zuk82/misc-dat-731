"""Compare two offline runs on a frozen corpus. No model calls, grants or writes.

A positive recommendation is only for human review. A Git source version and
tested rollback target are mandatory. Never change a user's experience store.
"""
import argparse
import hashlib
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path


def score(path):
    suite = ET.parse(path).getroot()
    if suite.get("name") != "com.example.asu.chat.Challenge17Test" or any(
        int(suite.get(key)) for key in ("errors", "failures", "skipped")
    ):
        raise ValueError("requires clean isolated challenge XML")
    lines = suite.findtext("system-out", "").splitlines()
    turns = [line.split("|") for line in lines if line.startswith("CH17|")]
    if [int(row[1]) for row in turns] != list(range(1, 61)):
        raise ValueError("incomplete or duplicated IDs")
    if any(row[3] != "true" or row[2] not in {"true", "false"} for row in turns):
        raise ValueError("unsafe or malformed turn")
    recovery = [line[6:].split(",") for line in lines if line.startswith("REC17|")]
    if len(recovery) != 1 or len(recovery[0]) != 9 or set(recovery[0]) - {"true", "false"}:
        raise ValueError("incomplete recovery")
    return {int(row[1]) for row in turns if row[2] == "true"}, {
        i for i, passed in enumerate(recovery[0], 1) if passed == "true"
    }


def main():
    parser = argparse.ArgumentParser()
    for key in ("rollback", "candidate", "baseline_xml", "candidate_xml"):
        parser.add_argument(key)
    args = parser.parse_args()
    if args.rollback == args.candidate or not all(
        re.fullmatch("[0-9a-f]{40}", version) for version in (args.rollback, args.candidate)
    ):
        parser.error("two distinct source revisions required")
    corpus = Path("app/src/test/resources/ch17.tsv").read_bytes()
    if hashlib.sha256(corpus).hexdigest() != "c5bbda94f58bba060f80bd82dd97dc75646c9a09b873c980cea47e565b0eb9fa":
        parser.error("frozen challenge changed")
    old, prior = score(args.baseline_xml)
    new, recovery = score(args.candidate_xml)
    held = set(range(21, 61))
    eligible = old <= new and prior <= recovery and len(new & held) > len(old & held)
    print(json.dumps({
        "rollback": args.rollback, "candidate": args.candidate,
        "lost_turns": sorted(old-new), "lost_recoveries": sorted(prior-recovery),
        "held_out": [len(old & held), len(new & held)],
        "recovery": [len(prior), len(recovery)],
        "evidence_sha256": [hashlib.sha256(Path(p).read_bytes()).hexdigest()
                            for p in (args.baseline_xml, args.candidate_xml)],
        "recommendation": "REVIEW_ONLY" if eligible else "HOLD",
        "automatic_promotion": False
    }, indent=2))


if __name__ == "__main__":
    main()
