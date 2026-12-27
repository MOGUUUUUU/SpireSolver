"""Regression gates for the matched, headless vanilla benchmark."""
import contextlib
import csv
import io
import json
from pathlib import Path
import tempfile
import unittest

from tools.bench.vanilla.compare import objective, summarize, verify


class VanillaComparisonTest(unittest.TestCase):
    def setUp(self):
        self.spec = dict(protocol='challenge', ascension=20, budgetMs=1200,
                         first=410, seeds=1, rounds=1)
        self.win = dict(case='a', seed='410', root='a'*43, round='0', status='verified',
                        path='vanilla', native='0', candidates='11', expanded='3', steps='14',
                        ms='12', victory='true', loss='3', potions='0', turn='2', length='5',
                        checked='true', diagnostic='', line='Strike', startHp='50', price='0',
                        checks='1', samples='0', inspectUs='4', planUs='6', replayUs='2',
                        invalid='0', deferred='1', budgetMs='1200', ascension='20')
        self.win['pass']='1'
        self.miss = dict(self.win, status='incomplete', victory='false', checked='false',
                         loss='', line='', turn='0', length='0', checks='0')

    def test_evidence(self):
        verify(self.win, self.spec)
        verify(self.miss, self.spec)
        verify(dict(self.win, loss='-5'), self.spec)
        for k,v in dict(checked='false', length='0', steps='0', victory='1', root='?'*43,
                        ms='nan', native='1', expanded='13', samples='1', checks='2',
                        status='mismatch', line=' ', ascension='0', budgetMs='5000').items():
            with self.subTest(key=k), self.assertRaises(ValueError):
                verify(dict(self.win, **{k:v}), self.spec)

    def test_objective(self):
        self.assertLess(objective(self.win), objective(self.miss))
        self.assertLess(objective(dict(self.win,loss='-1')), objective(self.win))
        self.assertLess(objective(self.win), objective(dict(self.win,loss='1',potions='1',price='2')))
        self.assertLess(objective(self.win), objective(dict(self.win,turn='3')))

    def compare(self, old, new):
        with tempfile.TemporaryDirectory() as name, contextlib.redirect_stdout(io.StringIO()):
            d=Path(name)
            (d/'protocol.json').write_text(json.dumps(self.spec), encoding='utf-8')
            for side,first in (('A',old),('B',new)):
                with (d/f'0-{side}.tsv').open('w', newline='', encoding='utf-8') as f:
                    w=csv.DictWriter(f, fieldnames=self.win, delimiter='\t')
                    w.writeheader()
                    w.writerow(first)
                    for i in range(1,16):
                        w.writerow(dict(self.win,case=str(i),root=str(i).zfill(43)))
            summarize(d)
            return json.loads((d/'summary.json').read_text(encoding='utf-8'))['runs'][0]

    def test_pair_scope(self):
        r=self.compare(dict(self.miss,status='unsupported'), self.win)
        self.assertEqual(15, r['old_common']['rows'])
        self.assertEqual(45, r['new_common']['loss'])
        self.assertEqual(3, r['new_only']['loss'])

    def test_detect_regressions(self):
        for old,new in [(self.win,dict(self.win,root='b'*43)), (self.win,self.miss),
                        (self.win,dict(self.win,loss='4')), (self.win,dict(self.win,invalid='1')),
                        (dict(self.miss,status='provenLoss'),self.miss)]:
            with self.assertRaises(ValueError):
                self.compare(old,new)
