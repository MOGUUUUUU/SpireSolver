"""Compare only identical game states. Retain refusals, timeouts and losses.

Each JVM writes one TSV. SHA-256 keys include stable game state, all RNG
words, player, ascension and potion policy. All timing includes capture
and the solver's own final replay, excluding the second independent replay.
"""
from __future__ import annotations

from collections import Counter
import csv
import json
import re
from pathlib import Path
import statistics
import sys


def read(path):
    with path.open(encoding='utf-8-sig', newline='') as f:
        return list(csv.DictReader(f, delimiter='\t'))


def checked(row):
    return row['checked'] == 'true'


def objective(row):
    if not checked(row):
        return (1,)
    loss = int(row['loss'])
    return (0, loss + int(row['price']), int(row['potions']), loss, int(row['turn']))


def verify(row, spec):
    win = checked(row)
    expected_checks = int(win)
    if row['status'] == 'mismatch':
        raise ValueError(('Native divergence', row['case'], row['seed'], row['diagnostic']))
    if row['status'] not in ('verified', 'unsupported', 'incomplete', 'provenLoss'):
        raise ValueError(('Invalid outcome', row))
    if (not re.fullmatch('[A-Za-z0-9_-]{43}', row['root']) or row['round'] != '0'
            or row['victory'] not in ('true', 'false') or row['checked'] not in ('true', 'false')
            or int(row['budgetMs']) != spec['budgetMs']
            or int(row['ascension']) != spec['ascension'] or not (0 < float(row['ms']) < float('inf'))
            or int(row['startHp']) < 1 or row['native'] != '0' or int(row['samples']) not in (0, 1)
            or int(row['checks']) != expected_checks or (row['path'] == 'vanilla' and int(row['samples']))
            or win != (row['victory'] == 'true') or win != (row['status'] == 'verified')
            or win != bool(row['loss']) or win != bool(row['line'].strip()) or win != (int(row['length']) > 0)
            or win and (int(row['turn']) < 1 or int(row['loss']) >= int(row['startHp']))
            or int(row['candidates']) < int(row['expanded'])
            or win and (int(row['candidates']) < 1 or int(row['steps']) < 1)
            or any(int(row[k]) < 0 for k in ('length', 'turn', 'invalid', 'deferred', 'pass'))
            or any(int(row[k]) < 0 for k in ('steps','expanded','potions','price','checks','replayUs','planUs','inspectUs'))):
        raise ValueError(('Invalid timing, route or numeric-only evidence',row))


def totals(rows):
    if not rows:
        return {}
    ms = sorted(float(r['ms']) for r in rows)
    return dict(rows=len(rows), outcomes=dict(Counter(x['status'] for x in rows)),
                paths=dict(Counter(x['path'] for x in rows)), ms=round(sum(ms),3),
                median_ms=round(statistics.median(ms),3), p95_ms=ms[(len(ms)*95-1)//100],
                **{k:sum(int(r[k]) for r in rows if r[k]) for k in
                   ('native','expanded','candidates','steps','checks','loss','turn','potions','price',
                    'invalid','deferred','inspectUs','planUs','replayUs')})


def summarize(folder):
    spec = json.loads((folder/'protocol.json').read_text(encoding='utf-8-sig'))
    n = {'basic':24,'challenge':16}[spec['protocol']]
    count = n*spec['seeds']
    start = spec['first']
    records = []
    summary = {'protocol':spec,'runs':[]}
    roots = None
    issues = []
    for rnd in range(spec['rounds']):
        a,b = (read(folder/f'{rnd}-{side}.tsv') for side in 'AB')
        if len(a)!=count or len(b)!=count:
            raise ValueError(('Truncated results',rnd,len(a),len(b),count))
        keys = [(r['case'],int(r['seed']),r['root']) for r in a]
        if (len(set(x[2] for x in keys))!=count or roots is not None and keys!=roots
                or len(set(x[0] for x in keys))!=n or len(set(x[:2] for x in keys))!=count
                or set(x[1] for x in keys)!=set(range(start,start+spec['seeds']))):
            raise ValueError('Duplicate or shifted roots')
        roots = keys
        shared_a,shared_b,new_b=[],[],[]
        scores = Counter()
        for old,new in zip(a,b):
            for r in (old,new):
                verify(r,spec)
            fixed = ('case','seed','root','startHp','ascension','budgetMs')
            if any(old[k]!=new[k] for k in fixed):
                raise ValueError(('Different starting states',old,new))
            if checked(new):
                if checked(old):
                    shared_a.append(old)
                    shared_b.append(new)
                else:
                    new_b.append(new)
            diff = 'better' if objective(new)<objective(old) else 'worse' if objective(new)>objective(old) else 'equal'
            lost_proof = old['status']=='provenLoss' and new['status']!='provenLoss'
            if new['status']=='unsupported' or diff=='worse' or int(new['invalid'])>0 or lost_proof:
                issues.append((rnd,new['case'],new['seed'],diff,new['diagnostic']))
            scores[diff]+=1
            record = dict(run=rnd, quality=diff, **{k:new[k] for k in fixed})
            for side,r in (('old',old),('new',new)):
                record.update({side+'_'+k:v for k,v in r.items() if k not in fixed+('round','line','diagnostic')})
            records.append(record)
        run = dict(index=rnd, quality=dict(scores), old=totals(a),new=totals(b),
                   old_common=totals(shared_a),new_common=totals(shared_b),new_only=totals(new_b))
        print(f"{rnd}   wins {len(shared_a)} shared, {len(new_b)} added   {dict(scores)}")
        for label in ('old','new','old_common','new_common','new_only'):
            group=run[label]
            if group:
                print(label,' '.join(f'{k}={group[k]}' for k in
                                    ('rows','loss','potions','native','expanded','candidates','steps','ms')))
        summary['runs'].append(run)
    summary['problems']=issues
    with (folder/'measurements.csv').open('w',newline='',encoding='utf-8-sig') as f:
        writer=csv.DictWriter(f, fieldnames=records[0])
        writer.writeheader()
        writer.writerows(records)
    (folder/'summary.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    if issues:
        raise ValueError(('Regressions or incomplete rule processing',len(issues),issues[:4]))


if __name__=='__main__':
    summarize(Path(sys.argv[1]))
