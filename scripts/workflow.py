"""Reviewed plan orchestration for qualify.py. No shell or implicit fallback."""
import hashlib
import json
import os
import shutil
from pathlib import Path

import affected
from qualify import command, execute, fingerprint, require, resources, safe, source
from qualify_guard import fixture_args, metadata, read, raise_error

HERE = Path(__file__).resolve().parent


def budget(root, policy):
    available = resources(root)
    for name, value in available.items():
        minimum = policy[name]
        require(type(minimum) is int and 0 < minimum <= value, name)
    return available


def previous(root, key, names):
    for receipt in sorted(root.glob('run-*/receipt.json')):
        if receipt.resolve() != receipt or not receipt.is_file():
            continue
        try:
            data = read(receipt)
            if data['status'] != 'passed' or data['key'] != key:
                continue
            stages = ('focused', 'release')
            require(all(data['steps'][s]['status'] == 'passed' for s in stages), 'partial pair')
            expected = {s + '/' + n for s in stages for n in data['plan'][s]['outputs']}
            directory = receipt.parent / 'artifacts'
            require(expected == output_names(directory), 'artifact set')
            require(names is None or set(names) == expected, 'unexpected outputs')
            actual = {}
            for name in sorted(expected):
                path = safe(directory, name)
                require(path.stat().st_nlink == 1, 'linked artifact')
                actual[name] = fingerprint(path)
            if actual == data['artifacts'] and fingerprint(receipt.parent / 'raw.log') == data['raw']:
                return dict(status='reused', origin=str(receipt), artifacts=actual, raw=data['raw'])
        except (OSError, ValueError, KeyError, TypeError):
            continue


def resolve_inputs(root, inputs, consumers, result):
    """An approved digest and exact producer key are both required."""
    require(type(consumers) is dict and consumers.keys() <= inputs.keys(), 'consumer inputs')
    sources, pairs = {}, {}
    origins = result['producers'] = {}
    for name, expected in inputs.items():
        path = safe(Path.cwd(), name)
        if name in consumers:
            ref = consumers[name]
            require(set(ref) == {'key', 'artifact'}, 'producer reference')
            key, artifact = ref['key'], ref['artifact']
            require(isinstance(key, str) and len(key) == 64 and
                    all(c in '0123456789abcdef' for c in key), 'producer key')
            if key not in pairs:
                pairs[key] = previous(root, key, None)
            pair = pairs[key]
            require(pair and pair['artifacts'].get(artifact) == expected, 'missing producer')
            origins[name] = pair['origin']
            path = safe(Path(pair['origin']).parent / 'artifacts', artifact)
        else:
            require(fingerprint(path) == expected, name)
        sources[name] = path
    return sources


def workflow(args, root, attempt, log, result):
    require(not args.trusted_local, 'no local override for workflows')
    policy = read(args.policy)
    plan = read(args.plan)
    require(policy['guard'] is True and policy['plan'] == fingerprint(args.plan), 'plan approval')
    require(type(policy['seconds']) is int and 0 < policy['seconds'] <= 86400, 'seconds')
    require(type(policy['environment']) is str and policy['environment'], 'environment')
    changes = affected.changed_paths(policy['base'], policy['tree'], policy['commit'], policy['allowed'])
    result.update(policy=policy, plan=plan, changed=sorted(changes), available=budget(root, policy))
    require(type(policy['allowed']) is list, 'explicit delta required')
    if 'metadata' in policy:
        result['metadata'] = metadata(policy['metadata'], plan['metadata'], policy['transition'])
    else:
        require('metadata' not in plan and 'transition' not in policy, 'metadata policy')
    require(type(policy['full']) is bool and type(policy['commit']) is str, 'full or commit')
    require(not args.hello or (fingerprint(args.plan)['sha256'] ==
            '72b519c2653cb2fbf60ecfa699eb381322fd3238e41f7978e5a4c7916fb2844a'
            and not policy.get('mounts')), 'only the bundled synthetic example')
    if plan.get('host') is True:
        require(set(plan) == {'host'} and not policy.get('mounts') and not policy.get('consumers'), 'host plan')
        selector = 'all' if policy['full'] else affected.host_selector(changes)
        result['selector'] = selector
        if not selector or args.preview:
            result['status'] = 'planned' if selector else 'skipped'
            return
        argv = affected.host_command(selector, policy['tree'], policy['disk'], policy['memory'])
        home = Path(os.environ['GRADLE_USER_HOME'])
        require(home.is_absolute() and home.resolve() == home and home.is_dir()
                and home.stat().st_uid == os.getuid() and not home.stat().st_mode & 0o077
                and home.stat().st_dev == root.stat().st_dev, 'private cache on store filesystem')
        require((HERE / 'host').stat().st_dev == root.stat().st_dev, 'host filesystem')
        env = dict(PATH=os.environ['PATH'], HOME=str(attempt), GRADLE_USER_HOME=str(home),
                   LC_ALL='C', TZ='UTC')
        result.update(stage='host', argv=argv)
        execute(argv, env, Path.cwd(), log, policy['seconds'], result)
        log.flush()
        result.update(status='passed', raw=fingerprint(attempt / 'raw.log'))
        return

    require(set(plan) <= {'focused', 'release', 'inputs', 'mounts', 'metadata'}, 'plan fields')
    stages = ('focused', 'release')
    paths, names = set(), []
    for stage in stages:
        row = plan[stage]
        require(set(row) == {'argv', 'outputs', 'paths'}, stage)
        for field in row:
            require(type(row[field]) is list and row[field] and
                    all(type(v) is str and v for v in row[field]), field)
        paths.update(row['paths'])
        for name in row['outputs']:
            safe(attempt, name)
            names.append(stage + '/' + name)
    require(len(set(names)) == len(names), 'duplicate output')
    inputs = plan.get('inputs', {})
    sources = resolve_inputs(root, inputs, policy.get('consumers', {}), result)
    require(plan.get('mounts', []) == policy.get('mounts', []), 'fixture mismatch')
    work = attempt / 'work'
    work.mkdir()
    for name in paths:
        safe(work / 'src', name)
    materialize = source(dict(commit=policy['commit'], tree=policy['tree'], paths=sorted(paths)), work)
    deps = paths | set(inputs)
    if args.plan.absolute().is_relative_to(Path.cwd()):
        deps.add(str(args.plan.absolute().relative_to(Path.cwd())))
    selected = affected.select_stages(changes, {'pair': deps})
    if not selected and not policy['full']:
        result.update(status='skipped')
        return
    tools = {name: fingerprint(HERE / (name + '.py'))
             for name in ('qualify', 'qualify_guard', 'affected', 'workflow')}
    key = hashlib.sha256(json.dumps([policy, plan, tools, args.hello], sort_keys=True).encode()).hexdigest()
    result.update(key=key, tools=tools, hello=args.hello)
    if args.hello:
        require(plan == read(HERE / 'examples/hello.json') and not inputs and not plan.get('mounts'),
                'only the bundled synthetic example')
    if not args.preview:
        cached = previous(root, key, names)
        if cached:
            result.update(cached)
            return
    materialize()
    if args.hello:
        for name in paths:
            require(fingerprint(work / 'src' / name)['sha256'] ==
                    '97259263c10a32e6af01ed04d56a38ea63da5a1a95a616a31961c6aec8473edc', 'hello bytes')
    (work / 'inputs').mkdir()
    for name, expected in inputs.items():
        dest = safe(work / 'inputs', name)
        dest.parent.mkdir(parents=True, exist_ok=True)
        with dest.open('xb') as stream:
            with sources[name].open('rb') as incoming:
                shutil.copyfileobj(incoming, stream)
        require(fingerprint(dest) == expected, name)
    binds = fixture_args(work, policy['mounts'], plan['mounts']) if plan.get('mounts') else []
    result['binds'] = binds
    if args.preview:
        result['status'] = 'planned'
        return
    (work / 'target').mkdir()
    artifacts = result['artifacts'] = {}
    steps = result['steps'] = {}
    for stage in stages:
        result['stage'] = stage
        step = steps[stage] = dict(available=budget(work, policy), start=log.tell())
        cmd, env = command(work, plan[stage]['argv'], args.hello)
        if not args.hello:
            index = cmd.index('--chdir')
            cmd[index:index] = ['--dir', '/work/target', '--bind', str(work / 'target'),
                                '/work/target', *binds]
        try:
            execute(cmd, env, work, log, policy['seconds'], step)
        finally:
            log.flush()
            step['end'] = log.tell()
        collect(work, attempt, plan[stage]['outputs'], stage, artifacts)
        step['status'] = 'passed'
    result.update(status='passed', raw=fingerprint(attempt / 'raw.log'))


def collect(work, attempt, expected, stage, artifacts):
    """Retain a closed set of regular output files without deleting anything."""
    out = work / 'out'
    actual = output_names(out)
    require(actual == set(expected), 'output set')
    for name in sorted(actual):
        path = safe(out, name)
        require(path.stat().st_nlink == 1, 'linked artifact')
        artifacts[stage + '/' + name] = fingerprint(path)
    dest = attempt / 'artifacts' / stage
    dest.parent.mkdir(exist_ok=True)
    out.rename(dest)


def output_names(out):
    require(out.is_dir() and not out.is_symlink(), 'unsafe output directory')
    actual = set()
    for directory, dirs, files in os.walk(out, onerror=raise_error):
        for name in dirs + files:
            item = Path(directory) / name
            require(not item.is_symlink(), 'linked output')
            if name in files:
                actual.add(str(item.relative_to(out)))
    return actual
