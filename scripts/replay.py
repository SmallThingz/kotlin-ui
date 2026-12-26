"""Offline native assertions over a pinned qualification origin."""
import hashlib
import json
from pathlib import Path
import shutil
import sys
import tempfile

from qualify import execute, fingerprint, require, safe
from qualify_guard import read
from workflow import budget, output_names

SESSION = Path(__file__).resolve().parents[1] / 'tests/session'
MODULES = [('verifier', 'spec.py'), ('wire', 'wire.py')]


def regular(path, limit):
    require(path.resolve() == path and path.is_file() and path.stat().st_nlink == 1
            and path.stat().st_size <= limit, 'expected bounded regular file')
    return fingerprint(path)


def check_origin(directory, pin):
    receipt = directory / 'receipt.json'
    require(regular(receipt, 262144)['sha256'] == pin, 'receipt digest')
    origin = read(receipt)
    require(origin['status'] == 'passed' and origin['exit'] == 0, 'passing origin required')
    files = origin['artifacts']
    base = directory / 'artifacts'
    require(0 < len(files) <= 32 and sorted(files) == sorted(origin['plan']['outputs'])
            and set(files) == output_names(base), 'artifact set')
    for name, stamp in files.items():
        require(regular(safe(base, name), 4194304) == stamp, 'artifact digest')
    return origin['key']


def report(path, policy):
    stamp = regular(path, 1048576)
    data = read(path)
    require(data['kind'] == 'native-replay' and data['stage'] == 'complete'
            and data['status'] == 'pass' and data['receipt_sha256'] == policy['receipt']
            and data['spec_sha256'] == policy['spec']
            and type(data['baseline_sandbox']) is bool, 'invalid replay result')
    return stamp, data['baseline_sandbox']


def replay(args, root, attempt, log, result):
    require(args.policy and not args.trusted_local and not args.hello, 'offline policy required')
    policy = read(args.policy)
    require(set(policy) == {'guard', 'replay', 'memory', 'disk', 'spec', 'receipt', 'verifier', 'wire'}
            and policy['replay'] is True and policy['guard'] is True, 'replay policy')
    result.update(kind='offline-assertions', available=budget(root, policy), policy=policy)
    spec = args.plan.absolute()
    require(regular(spec, 16384)['sha256'] == policy['spec'], 'spec digest')
    for field, name in MODULES:
        require(regular(SESSION / name, 262144)['sha256'] == policy[field], field)
    result['producer'] = check_origin(args.evidence, policy['receipt'])
    interpreter = Path(sys.executable).resolve()
    identity = dict(policy=policy, interpreter=fingerprint(interpreter), version=sys.version,
                    tools={name: fingerprint(Path(__file__).with_name(name + '.py'))
                           for name in ('replay', 'qualify', 'qualify_guard', 'workflow')})
    key = hashlib.sha256(json.dumps(identity, sort_keys=True).encode()).hexdigest()
    result.update(key=key, identity=identity)
    if args.preview:
        result.update(status='planned')
        return
    for prior in sorted(root.glob('run-*/receipt.json')):
        try:
            if prior.resolve() != prior or not prior.is_file():
                continue
            data = read(prior)
            if (data.get('kind') != 'offline-assertions' or data.get('key') != key
                    or data.get('status') != 'passed' or data.get('exit') != 0):
                continue
            stamp, sandbox = report(prior.parent / 'raw.log', policy)
            if stamp == data['raw']:
                result.update(status='reused', origin=str(prior), raw=stamp, baseline_sandbox=sandbox)
                return
        except (OSError, TypeError, ValueError, KeyError, AttributeError, RuntimeError):
            continue
    result.update(stage='replay')
    with tempfile.TemporaryDirectory(dir=attempt) as tmp:
        for field, name in MODULES:
            copy = Path(tmp) / name
            shutil.copyfile(SESSION / name, copy)
            require(regular(copy, 262144)['sha256'] == policy[field], field)
        argv = [str(interpreter), '-E', '-B', '-s', '-S', str(Path(tmp) / 'spec.py'),
                str(spec), str(args.evidence), policy['receipt']]
        execute(argv, {'LC_ALL': 'C', 'TZ': 'UTC'}, attempt, log, 10, result)
    log.flush()
    stamp, sandbox = report(attempt / 'raw.log', policy)
    result.update(status='passed', raw=stamp, baseline_sandbox=sandbox, stage='complete')
