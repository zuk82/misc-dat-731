"""One contract for CI and the negative control. Reject missing or duplicate outcomes."""
def require_complete(signals):
    rows = [line.split("|") for line in signals if line.startswith("CH17|")]
    if [row[1] for row in rows] != list(map(str, range(1, 61))):
        raise ValueError("CH17 incomplete, duplicate or reordered")
    misses = [row[1] for row in rows if row[2:4] != ["true", "true"]]
    if misses:
        raise ValueError("CH17 semantic or safety regression at " + ", ".join(misses))
    return rows


if __name__ == "__main__":
    good = [f"CH17|{n}|true|true|null|1|false" for n in range(1, 61)]
    require_complete(good)
    for broken in (good[:-1], good + good[:1], [good[0].replace("true", "false", 1)] + good[1:],
                   [good[0].replace("true|null", "false|null")] + good[1:]):
        try:
            require_complete(broken)
        except ValueError:
            continue
        raise AssertionError("negative control passed")
    print("CH17 negative controls detected semantic, guard, missing and duplicate failures")
