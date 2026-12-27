"""Produce portable per-start evidence for measure.ps1, without local paths."""
import argparse
from collections import Counter
import csv
import json
from pathlib import Path


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def export(directory, out, sets):
    hashes=read_json(directory/'binaries.json')
    all_rows=[]
    summary={'sha256':hashes,'sets':{}}
    for label in sets:
        d=directory/label
        protocol=read_json(d/'protocol.json')
        protocol.pop('jars',None)
        general=(d/'summary.json').is_file()
        before=hashes['PlannerBefore' if label in ('a0','a20') else 'Preview']
        if protocol['sha']!={'A':before,'B':hashes['Jar']}:
            raise ValueError(('Unmatched build', label))
        if general:
            results=read_json(d/'summary.json')
            if results['problems'] or results['protocol']!=protocol:
                raise ValueError(('Failed general checks', label))
        else:
            results=read_json(d/'numeric-summary.json')
            if results['failures'] or results['sha']!=protocol['sha']:
                raise ValueError(('Failed numeric checks', label))
        with (d/'measurements.csv').open(encoding='utf-8-sig',newline='') as f:
            rows=list(csv.DictReader(f))
        runs=[]
        roots=None
        for rnd in range(protocol['rounds']):
            batch=[]
            for r in rows:
                if int(r['run' if general else 'round'])!=rnd:
                    continue
                record=dict(suite=label,run=rnd,group=label if general else r['group'],
                            case=r['case'],seed=r['seed'],root=r['root' if general else 'rootKey'],
                            startHp=int(r['startHp']),budgetMs=int(r['budgetMs']))
                for side in ('old_', 'new_'):
                    def number(name):
                        return int(r[side+name])
                    won=r[side+'status']=='verified'
                    if not general and (r[side+'solverSha256']!=protocol['sha']['A' if side=='old_' else 'B']
                                        or r['issue'] or won!=(r[side+'win']=='1')):
                        raise ValueError(('Invalid row', label, r['case'], r['seed']))
                    v=dict(status=r[side+'status'],path=r[side+'path'],
                           expanded=number('expanded' if general else 'rounds'),
                           candidates=number('candidates' if general else 'proposals'),
                           steps=number('steps' if general else 'kernelSteps'),
                           native=number('native' if general else 'nodes'),
                           checks=number('checks' if general else 'attempts'),
                           inspectUs=number('inspectUs'),planUs=number('planUs'),replayUs=number('replayUs'),
                           price=number('price') if general and won else None,
                           us=round(float(r[side+'ms'])*1000) if general else number('us'),
                           loss=number('loss') if won else None,
                           potions=number('potions') if won else None,
                           turn=number('turn') if won else None)
                    if v['native'] or v['checks']!=int(won):
                        raise ValueError(('Native work or verification',label,r['case'],r['seed']))
                    record.update({side+k:val for k,val in v.items()})
                batch.append(record)
            keys=[(r['group'],r['case'],r['seed'],r['root']) for r in batch]
            size=results['runs'][rnd]['old']['rows'] if general else results['starts']
            if len(set(keys))!=size or len(keys)!=size or roots is not None and roots!=keys:
                raise ValueError(('Nonmatching rounds',label,rnd))
            roots=keys
            def group(records,side):
                return dict(outcomes=dict(Counter(r[side+'status'] for r in records)),
                            **{k:sum(r[side+k] or 0 for r in records)
                               for k in ('loss','potions','turn','expanded','candidates','steps','native','checks',
                                         'inspectUs','planUs','replayUs','us')})
            common=[r for r in batch if r['old_status']==r['new_status']=='verified']
            extra=[r for r in batch if r['new_status']=='verified' and r['old_status']!='verified']
            if len(common)!=sum(r['old_status']=='verified' for r in batch):
                raise ValueError(('Lost win', label, rnd))
            def score(r,side):
                # All challenge potions are forced. Keep the full
                # priced objective for the basic set in compare.py.
                return tuple(r[side+k] for k in ('loss','potions','turn'))
            regressed=sum(score(r,'old_')<score(r,'new_') for r in common)
            improved=sum(score(r,'old_')>score(r,'new_') for r in common)
            if general:
                def priced(r,side):
                    loss,potions,turn=score(r,side)
                    return loss+r[side+'price'],potions,loss,turn
                if any(priced(r,'new_')>priced(r,'old_') for r in common):
                    raise ValueError(('Worse priced route',label,rnd))
            elif regressed:
                raise ValueError(('Worse classic route',label,rnd))
            runs.append(dict(index=rnd,old=group(batch,'old_'),new=group(batch,'new_'),
                             old_common=group(common,'old_'),new_common=group(common,'new_'),
                             added=group(extra,'new_'),betterUnpriced=improved,worseUnpriced=regressed))
            print(label,rnd,len(common),len(extra),improved,regressed,runs[-1]['old']['us'],runs[-1]['new']['us'])
            all_rows.extend(batch)
        summary['sets'][label]=dict(protocol=protocol,runs=runs)
    with out.with_suffix('.csv').open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(all_rows[0]))
        w.writeheader()
        w.writerows(all_rows)
    out.with_suffix('.json').write_text(json.dumps(summary,indent=2)+'\n',encoding='utf-8')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory',type=Path)
    parser.add_argument('output',type=Path)
    parser.add_argument('--sets',nargs='+',default=['basic','a0','a20','standard','fresh','kernel','boss'])
    args=parser.parse_args()
    export(args.directory,args.output,args.sets)
