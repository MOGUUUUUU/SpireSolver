import unittest

if __package__:
    from . import batch_audit as batch, qualification as q
    from .test_report import row
else:
    import batch_audit as batch, qualification as q
    from test_report import row


class BatchTest(unittest.TestCase):
    config = dict(solverSha256="A"*64, audit=True, groups="mixed,battle-bench,,2,0,0,False;seed1000,battle-bench,,2,1000,0,False")
    record = row("opt", errors=0).replace("BENCH ", "AUDIT ")
    done = "AUDIT DONE pairs=32 failures=0"

    def test_delimited(self):
        def group(name):
            return ["INFO AUDIT GROUP "+name] + 32*[self.record] + [self.done]
        lines = group("mixed") + group("seed1000")
        data = batch.unpack(self.config, lines)
        self.assertEqual(list(data), ["mixed", "seed1000"])
        self.assertEqual(data["seed1000"][-1]["solverSha256"], "A"*64)
        for bad in (lines[1:], lines[:-1], lines[:33] + lines[34:], group("mixed"),
                    group("mixed")*2, group("seed1000") + group("mixed"), lines+[self.record]):
            with self.assertRaises(ValueError):
                batch.unpack(self.config, bad)

    def test_integrity(self):
        lines = ["AUDIT GROUP mixed"] + 32*[self.record] + [self.done]
        run = dict(self.config, groups="mixed")
        for change in (dict(audit=False), dict(solverSha256="bad"), dict(groups=".."), dict(groups="mixed;mixed")):
            with self.assertRaises(ValueError):
                batch.unpack(dict(run, **change), lines)
        for a,b in (("errors=0", "errors=1"), ("opt", "base"), ("verified=1", "verified=0"),
                    ("clean=1", "clean=0"), ("failures=0", "failures=1"), ("pairs=32", "pairs=31")):
            with self.assertRaises(ValueError):
                batch.unpack(run, [line.replace(a,b) for line in lines])

    def test_holdout_has_distinct_group_names_and_its_own_grid(self):
        groups, lines = [], []
        for name in q.RUN_OFFSETS:
            mode, count, repeats = q.PROTOCOLS[name]
            groups.append(f"{name},{mode},,{repeats},{q.RUN_OFFSETS[name]},95047,False")
            lines.append("AUDIT GROUP " + name)
            for case, rep, seed, opening in q.expected_grid(name):
                raw = row("opt", case=case, rep=rep, seed=seed, opening=opening, suite=mode, errors=0)
                lines.append(raw.replace("BENCH ", "AUDIT "))
            lines.append(f"AUDIT DONE pairs={count*repeats} failures=0")
        config = dict(self.config, groups=";".join(groups))
        checked = batch.unpack(config, lines)
        self.assertEqual(list(checked), [*q.HOLDOUT, *q.VALIDATION, *q.CROSSCHECK, *q.SHUFFLE])
        self.assertEqual(sum(map(len, checked.values())), 1760)
        for a, b in (("141700810", "80377075"), ("80377075", "231963099"), ("77118823", "34385807"), ("231963099", "77118823"), ("95047", "95046"), ("False", "True"), (",field,", ",midfight,")):
            with self.assertRaises(ValueError):
                batch.unpack(dict(config, groups=config["groups"].replace(a, b)), lines)
        lines[1] = lines[1].replace("seed=77118927", "seed=34385911")
        with self.assertRaises(ValueError):
            batch.unpack(config, lines)
