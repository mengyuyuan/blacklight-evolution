"""Verify and collect a local release candidate. Does not upload or approve releases."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import tempfile
import shutil
import subprocess
import tomllib
from pathlib import Path
import sys
sys.path.insert(0, str(Path(__file__).resolve().parent))  # sibling helper when loaded by path (tests, CI)
from release_classes import production_classes as select_source_classes, verify_internal_closure
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


PROFILE_DATA_NAMES = {
    'combat-motion-tuning.data', 'consume-placement.data', 'consume-receiver-events.data',
    'receiver-poses.data', 'hunter-consume.data', 'hammer-scales.data', 'weapon-attack-scales.data', 'armor-growth.data',
    'camera-profile.data', 'camera-events.data', 'camera-film.data', 'health-hud.data', 'evolved-poses.data',
}


XZ_DEPENDENCY_SHA256 = '95c63c1a55b22dd6453890a419cc1a640f790bbf7d8ae82db1e30aefefb08888'


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def require(condition: bool, message: str) -> None:
    if not condition:
        raise RuntimeError(message)


def java_class_names(root: Path) -> set[str]:
    names = set()
    for path in root.rglob('*.java'):
        match = re.search(r'^\s*package\s+([\w.]+)\s*;', path.read_text(encoding='utf-8'), re.MULTILINE)
        prefix = match.group(1).replace('.', '/') + '/' if match else ''
        names.add(prefix + path.stem)
    return names


def production_classes(repo: Path, class_root: Path) -> list[Path]:
    production = {name for name in java_class_names(repo / 'src/main/java')
                  if name != RETIRED_MODEL and name.rsplit('/', 1)[-1] not in ('package-info', 'module-info')}
    selected = select_source_classes({path.relative_to(class_root).as_posix(): path.read_bytes()
                                      for path in class_root.rglob('*.class')}, repo / 'src/main/java')
    classes = [class_root / name for name in selected]
    require(bool(classes), 'No compiled production classes to verify')
    compiled = {path.relative_to(class_root).as_posix()[:-6].split('$', 1)[0] for path in classes}
    require(production <= compiled, f'Production sources were not compiled: {sorted(production - compiled)}')
    return classes


def same_stream_content(left, right) -> bool:
    while True:
        a, b = left.read(1024 * 1024), right.read(1024 * 1024)
        if a != b:
            return False
        if not a:
            return True


def manifest_values(data: bytes) -> dict[str, str]:
    text = data.decode('utf-8').replace('\r\n', '\n').replace('\n ', '')
    return dict(line.split(': ', 1) for line in text.splitlines() if ': ' in line)


def git(repo: Path, *args: str) -> bytes:
    return subprocess.check_output(['git', '-C', str(repo), *args])


def profile_inventory(directory: Path) -> dict[str, str]:
    require(directory.is_dir(), f'Missing motion input directory: {directory}')
    files = sorted(p for p in directory.iterdir()
                   if p.is_file() and (p.suffix == '.json' or p.name in PROFILE_DATA_NAMES))
    require(bool(files), f'Empty motion input profile: {directory}')
    require(not any(p.is_symlink() for p in files), f'Motion symlinks need explicit review: {directory}')
    return {p.name: digest(p.read_bytes()) for p in files}


def repository_profile(repo: Path) -> dict[str, str]:
    manifest = json.loads((repo / 'art/motion-profile-manifest.json').read_bytes())
    require(manifest.get('version') == 1 and isinstance(manifest.get('files'), dict), 'Invalid repository motion manifest')
    expected = {}
    for name, entry in manifest['files'].items():
        require(Path(name).name == name and not any(c in name for c in '/\\'), f'Invalid motion manifest filename: {name}')
        path = repo / 'art/motion-profile' / name
        require(path.is_file() and not path.is_symlink(), f'Missing repository motion: {name}')
        data = path.read_bytes()
        require(len(data) == entry['bytes'], f'Repository motion manifest size mismatch: {name}')
        sha = digest(data)
        if entry.get('sha256') is not None:
            require(sha == entry['sha256'], f'Repository motion manifest hash mismatch: {name}')
        expected[name] = sha
    require(profile_inventory(repo / 'art/motion-profile') == expected, 'Repository motion inventory differs from its manifest')
    return expected


def source_snapshot(repo: Path, output: Path | None, baseline: dict[str, str] | None = None) -> dict[str, str]:
    tracked = {p.decode('utf-8') for p in git(repo, 'ls-files', '-z').split(b'\0') if p}
    untracked = {p.decode('utf-8') for p in git(repo, 'ls-files', '--others', '--exclude-standard', '-z').split(b'\0') if p}
    root_files = {'README.md', 'LICENSE', 'THIRD_PARTY_ASSETS.md', 'THIRD_PARTY_NOTICES.md',
                  'CONTRIBUTING.md', 'TEMPLATE_LICENSE.txt', 'build.gradle', 'settings.gradle',
                  'gradle.properties', 'gradlew', 'gradlew.bat', '.gitignore', '.gitattributes'}

    def allowed(name: str) -> bool:
        return (name in root_files or name.startswith(('src/', 'gradle/', '.github/', 'docs/', 'config-presets/'))
                or name.startswith(('tools/', 'art/')) and name in tracked
                or name == 'tools/package_release.py')

    files = sorted(name for name in tracked | untracked if allowed(name) and (repo / name).is_file())
    baseline = repository_profile(repo) if baseline is None else baseline
    payloads = {}
    for name in files:
        require('bundled_motions/' not in name, 'Private motion data found in source tree')
        path = repo / name
        require(not path.is_symlink(), f'Source symlink needs explicit review: {name}')
        require(path.resolve().is_relative_to(repo.resolve()), f'Source path escapes repository: {name}')
        data = path.read_bytes()
        if name.startswith('art/motion-profile/'):
            motion_name = name[len('art/motion-profile/'):]
            require(motion_name == 'README.md' or motion_name in baseline and digest(data) == baseline[motion_name],
                    f'Unexpected/changed baseline motion in source snapshot: {name}')
        payloads[name] = data
    hashes = {name: digest(data) for name, data in payloads.items()}
    if output is None:
        return hashes
    with ZipFile(output, 'w', compression=ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in payloads.items():
            info = ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = ZIP_DEFLATED
            info.external_attr = (0o100755 if name == 'gradlew' else 0o100644) << 16
            archive.writestr(info, data)
        info = ZipInfo('SOURCE_MANIFEST.json', date_time=(2026, 1, 1, 0, 0, 0))
        info.compress_type = ZIP_DEFLATED
        info.external_attr = 0o100644 << 16
        archive.writestr(info, json.dumps(hashes, ensure_ascii=False, indent=2))
    with ZipFile(output) as archive:
        require(json.loads(archive.read('SOURCE_MANIFEST.json')) == hashes, 'Source manifest identity mismatch')
        for name, sha in hashes.items():
            require(digest(archive.read(name)) == sha, f'Source snapshot identity mismatch: {name}')
    return hashes



def verify_compact_motions(repo: Path, build: Path, jar: Path, profile: Path) -> None:
    """The same bounded Java decoder must restore every original input byte."""
    classes = build / 'classes/java/resourceTools'
    require((classes / 'CompactMotionPacker.class').is_file(), 'Compile resourceTools classes before checking compact motions')
    java_home = os.environ.get('JAVA_HOME')
    java = str(Path(java_home) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')) if java_home else shutil.which('java')
    require(bool(java), 'Java 17 is required to verify the exact compact motion originals')
    temporary_root = build / 'tmp/compact-verification'
    temporary_root.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='decoder-', dir=temporary_root) as directory:
        target = Path(directory).resolve()
        require(target.is_relative_to(temporary_root.resolve()), 'Decoder temporary path escaped its build directory')
        with ZipFile(jar) as archive:
            metadata = json.loads(archive.read('META-INF/jarjar/metadata.json'))
            libraries = [item for item in metadata['jars'] if item['identifier'] == {'group': 'org.tukaani', 'artifact': 'xz'}]
            require(len(libraries) == 1 and libraries[0]['version']['artifactVersion'] == '1.10', 'Missing tested pure-Java XZ dependency')
            name = libraries[0]['path']
            require(name.startswith('META-INF/jarjar/') and '..' not in name.split('/'), 'Invalid embedded decoder path')
            library = target / 'xz.jar'
            library.write_bytes(archive.read(name))
        command = [java, '-Xmx512m', '-XX:ActiveProcessorCount=2', '-cp', os.pathsep.join((str(classes), str(library))),
                   'CompactMotionPacker', '--verify', str(jar), str(profile)]
        result = subprocess.run(command, capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=600)
        require(result.returncode == 0, f'Exact compact motion restoration failed: {result.stdout}\n{result.stderr}')


# The optional YSM source assets stay in the checkout. Gradle drops outfit 3.
RETIRED_MODEL = 'com/codex/blacklight/client/model/MercerArmorMesh'
RETIRED_RESOURCES = {'assets/blacklight/models/mercer_armor.json',
                     'assets/blacklight/textures/entity/mercer_armor.png'}
TUTORIAL_ROOT = 'assets/blacklight/tutorials/'
GEOMETRY = {'models/greene_fullbody.mesh.gz', 'models/greene_outbreak_fullbody.mesh.gz',
            'models/greene_execution_strands.bin.gz', 'wing_models/precision_rigid.bin.gz'}


def verify_retired_model(repo: Path, names: set[str]) -> None:
    require((repo / 'src/main/java' / (RETIRED_MODEL + '.java')).is_file(), 'Missing optional model source')
    require(not any(n == RETIRED_MODEL + '.class' or n.startswith(RETIRED_MODEL + '$') for n in names),
            'Retired model class leaked into JAR')
    for name in RETIRED_RESOURCES:
        require((repo / 'src/main/resources' / name).is_file(), f'Missing optional model input: {name}')
        require(name not in names, f'Retired model leaked into JAR: {name}')


def run_visual_verifier(java: str, jar: Path, classes: Path, args: list[str], timeout: int) -> subprocess.CompletedProcess:
    """Execute the shipped decoders using the same embedded XZ dependency as the game."""
    with tempfile.TemporaryDirectory(dir=classes.parent.parent) as directory:
        library = Path(directory) / 'xz.jar'
        with ZipFile(jar) as archive:
            metadata = json.loads(archive.read('META-INF/jarjar/metadata.json'))
            libraries = [item for item in metadata['jars']
                         if item['identifier'] == {'group': 'org.tukaani', 'artifact': 'xz'}]
            require(len(libraries) == 1 and libraries[0]['version']['artifactVersion'] == '1.10',
                    'Missing tested visual decoder dependency')
            name = libraries[0]['path']
            require(name.startswith('META-INF/jarjar/') and '..' not in name.split('/'), 'Invalid XZ library path')
            payload = archive.read(name)
            require(digest(payload) == XZ_DEPENDENCY_SHA256,
                    'Unexpected XZ library bytes')
            library.write_bytes(payload)
        return subprocess.run([java, '-Xmx384m', '-Djava.awt.headless=true', '-XX:ActiveProcessorCount=2',
                               '-cp', os.pathsep.join(map(str, (jar, classes, library))), *args],
                              capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=timeout)


def verify_compact_visuals(repo: Path, build: Path, jar: Path, names: set[str]) -> set[str]:
    """Only accept replacements checked against every source pixel, delay and decoded mesh byte."""
    root = repo / 'src/main/resources'
    clips = {p.relative_to(root).as_posix() for p in (root / TUTORIAL_ROOT).glob('*.gif') if p.is_file()}
    expected = {n[:-4] + '.blt' for n in clips}
    require(clips and not clips.intersection(names) and expected == {n for n in names if n.endswith('.blt')},
            'Missing, duplicate or unexpected tutorial clip')
    classes = build / 'classes/java/resourceTools'
    require((classes / 'CompactAssetPacker.class').is_file(), 'Compile resourceTools before checking visuals')
    for decoder in ('TutorialFrames', 'PackedGeometry', 'CompactStreams'):
        require(f'com/codex/blacklight/util/{decoder}.class' in names, f'Missing visual decoder: {decoder}')
    home = os.environ.get('JAVA_HOME')
    java = str(Path(home) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')) if home else shutil.which('java')
    require(bool(java), 'A Java runtime is required to check visuals')
    result = run_visual_verifier(java, jar, classes, ['CompactAssetPacker', '--verify', str(jar), str(root)], 600)
    require(result.returncode == 0, f'Compact visual restoration failed: {result.stdout}\n{result.stderr}')
    require(re.findall(r'^VERIFIED tutorials=(\d+) ', result.stdout, re.MULTILINE) == [str(len(clips))],
            'Incomplete tutorial verification')
    models = set(re.findall(r'^VERIFIED model=(\S+) raw=', result.stdout, re.MULTILINE))
    require(models == GEOMETRY, 'Incomplete geometry verification')
    rigs = set(re.findall(r'^VERIFIED rig=(\S+) raw=', result.stdout, re.MULTILINE))
    require(len(rigs) == 9 and {'assets/blacklight/' + rig + '.blx' for rig in rigs}
            == {n for n in names if n.endswith('.blx')}, 'Incomplete, duplicated or unexpected compact rig')
    return clips | {'assets/blacklight/' + model for model in models | rigs}


def geographic_city_selected(repo: Path, archive: ZipFile, verified_maps: set[str] | None = None) -> bool:
    name = 'data/blacklight/city/generation.json'
    names = set(archive.namelist())
    if name not in names:
        return False
    profile = json.loads(archive.read(name))
    require(profile.get('schema') == 1 and profile.get('mode') in ('archive', 'geographic'), 'Invalid city generation profile')
    if profile['mode'] != 'geographic':
        return False
    require(archive.read(name) == (repo / 'src/main/resources' / name).read_bytes(), 'Stale geographic generation profile')
    require(not any(n.startswith(('data/blacklight/city/los_angeles_full/', 'data/blacklight/city/los_angeles_compact/'))
                    for n in names), 'Baked municipal archives leaked into the geographic package')
    for city in ('shenzhen', 'los_angeles'):
        index_name = f'data/blacklight/worldmap/{city}/index.json'
        index = json.loads(archive.read(index_name))
        require(index.get('schema') == 1 and index.get('region') == city and index.get('tiles'), f'Missing geographic city: {city}')
        for tile in index['tiles']:
            tile_name = f"data/blacklight/worldmap/{city}/{tile['x']}_{tile['z']}.json.gz"
            require(tile_name in names or tile_name[:-3] + '.xz' in names
                    or (verified_maps is not None and tile_name in verified_maps),
                    f'Missing geographic tile: {tile_name}')
    require('data/blacklight/city/futian/map.json' in names
            and 'data/blacklight/city/los_angeles/map.json' in names, 'Authored city cores must be retained')
    return True


def verify_compact_molt(repo: Path, build: Path, jar: Path) -> set[str]:
    classes = build / 'classes/java/resourceTools'
    require((classes / 'CompactMoltPacker.class').is_file(), 'Compile resourceTools classes before checking Greene clips')
    java_home = os.environ.get('JAVA_HOME')
    java = str(Path(java_home) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')) if java_home else shutil.which('java')
    require(bool(java), 'A Java runtime is required to verify Greene clips')
    with ZipFile(jar) as archive:
        require('com/codex/blacklight/util/MoltAnimationData.class' in archive.namelist(),
                'Missing shipped Greene animation decoder')
    # Load the decoder shipped in the mod and the build-only verifier from resourceTools.
    result = run_visual_verifier(java, jar, classes, ['CompactMoltPacker', '--verify', str(repo / 'src/main/resources'), str(jar)], 180)
    require(result.returncode == 0, f'Exact Greene clip restoration failed: {result.stdout}\n{result.stderr}')
    clips = set(re.findall(r'^VERIFIED (\S+) decodedBytes=', result.stdout, re.MULTILINE))
    require(clips == {'scene.bin.gz', 'clamber.bin.gz'}, 'Incomplete Greene clip verification')
    return {'assets/blacklight/greene/molt/' + name for name in clips}


def verify_compact_maps(repo: Path, build: Path, jar: Path) -> set[str]:
    classes = build / 'classes/java/resourceTools'
    require((classes / 'CompactMapPacker.class').is_file(), 'Compile resourceTools classes before checking compact maps')
    java_home = os.environ.get('JAVA_HOME')
    java = str(Path(java_home) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')) if java_home else shutil.which('java')
    require(bool(java), 'Java 17 is required to verify the compact maps')
    temporary_root = build / 'tmp/compact-map-verification'
    temporary_root.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='decoder-', dir=temporary_root) as directory:
        with ZipFile(jar) as archive:
            metadata = json.loads(archive.read('META-INF/jarjar/metadata.json'))
            libraries = [item for item in metadata['jars'] if item['identifier'] == {'group': 'org.tukaani', 'artifact': 'xz'}]
            require(len(libraries) == 1 and libraries[0]['version']['artifactVersion'] == '1.10', 'Missing tested map decoder')
            name = libraries[0]['path']
            require(name.startswith('META-INF/jarjar/') and '..' not in name.split('/'), 'Invalid embedded map decoder path')
            library = Path(directory) / 'xz.jar'
            library.write_bytes(archive.read(name))
        command = [java, '-Xmx384m', '-XX:ActiveProcessorCount=2', '-cp', os.pathsep.join((str(classes), str(library))),
                   'CompactMapPacker', '--verify', str(jar), str(repo / 'src/main/resources')]
        result = subprocess.run(command, capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=600)
        require(result.returncode == 0, f'Exact compact map restoration failed: {result.stdout}\n{result.stderr}')
    # CompactMapPacker walks these same roots and compares every decoded tile with its source.
    # Require complete coverage, including tiles stored in multi-tile .bmr regions.
    root = repo / 'src/main/resources'
    maps = {p.relative_to(root).as_posix() for folder in ('worldmap', 'city/futian', 'city/los_angeles')
            for p in (root / 'data/blacklight' / folder).rglob('*.gz') if p.is_file()}
    require(maps and re.findall(r'^VERIFIED exactMaps=(\d+) ', result.stdout, re.MULTILINE) == [str(len(maps))],
            'Incomplete logical map verification')
    return maps


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--build-dir', type=Path, help='Defaults to <repo>/build')
    parser.add_argument('--output', type=Path, help='Defaults to release/local-<version>-<profile>')
    parser.add_argument('--profile', choices=('bundled', 'external-profile'), default='bundled')
    parser.add_argument('--private-motion-directory', type=Path, help='Exact external-profile build input directory')
    parser.add_argument('--verify-only', action='store_true', help='Verify inputs and artifacts without writing a release directory')
    parser.add_argument('--directory-only', action='store_true', help='Verify a prepared ordinary folder instead of a transport ZIP; requires --verify-only and --output')
    args = parser.parse_args()
    if args.directory_only and (not args.verify_only or args.output is None):
        parser.error('--directory-only requires --verify-only and --output')
    repo = args.repo.resolve()
    build = (args.build_dir or repo / 'build').resolve()
    props = dict(line.split('=', 1) for line in (repo / 'gradle.properties').read_text(encoding='utf-8').splitlines()
                 if '=' in line and not line.lstrip().startswith('#'))
    version = props['mod_version']
    stem = f"{props['mod_archive_name']}-MC{props['minecraft_version']}-Forge-{version}"
    jar = build / 'libs' / f'{stem}-{args.profile}.jar'
    dist = build / 'distributions' / f'{stem}-{args.profile}.zip'
    require(jar.is_file() and (args.directory_only or dist.is_file()), f'Build the requested {args.profile} artifacts first')
    notices = ('LICENSE', 'THIRD_PARTY_ASSETS.md', 'THIRD_PARTY_NOTICES.md')
    external = args.profile == 'external-profile'
    baseline = repository_profile(repo)
    if external:
        require(args.private_motion_directory is not None, 'Provide the exact --private-motion-directory used for this build')
        expected = profile_inventory(args.private_motion_directory.resolve())
        require(set(baseline) <= set(expected), 'External profile is missing baseline runtime motion files')
    else:
        require(args.private_motion_directory is None, '--private-motion-directory only applies to external-profile builds')
        expected = baseline
    with ZipFile(jar) as archive:
        names = set(archive.namelist())
        require(len(names) == len(archive.namelist()), 'Duplicate JAR entries')
        meta = tomllib.loads(archive.read('META-INF/mods.toml').decode('utf-8'))
        mod = next(m for m in meta['mods'] if m['modId'] == props['mod_id'])
        require(mod['version'] == version and '末者' in mod['authors'], 'Version or original author mismatch')
        manifest = manifest_values(archive.read('META-INF/MANIFEST.MF'))
        require(manifest.get('Blacklight-Build-Profile') == args.profile, 'Build profile mismatch')
        require(manifest.get('Blacklight-Motion-Source') == ('external' if external else 'repository'),
                'Motion source marker mismatch')
        require(manifest.get('Blacklight-Bundled-Motions') == 'true', 'Missing bundled profile marker')
        require(manifest.get('Blacklight-Public-Release-Ready') == 'false', 'This collector cannot approve public releases')
        for name in notices:
            require(archive.read(name) == (repo / name).read_bytes(), f'Stale or missing notice: {name}')
        motion_prefix = 'blacklight/bundled_motions/'
        compact_motions = any(name.startswith(motion_prefix) and name.endswith('.jz') for name in names)
        if compact_motions:
            verify_compact_motions(repo, build, jar, args.private_motion_directory.resolve() if external else repo / 'art/motion-profile')
            logical = [name[len(motion_prefix):-3] if name.endswith('.jz') else name[len(motion_prefix):]
                       for name in names if name.startswith(motion_prefix) and not name.endswith('/')
                       and name != motion_prefix + 'compact-index.json']
            require(len(logical) == len(set(logical)) and set(logical) == set(expected), 'Compact logical motion inventory differs')
            motions = dict(expected)  # Every archived decoded byte was compared above.
        else:
            motions = {name[len(motion_prefix):]: digest(archive.read(name)) for name in sorted(names)
                       if name.startswith(motion_prefix) and not name.endswith('/')}
        verify_retired_model(repo, names)
        verified_maps = verify_compact_maps(repo, build, jar) if any(n.endswith(('.xz', '.bmr')) for n in names) else set()
        geographic_city = geographic_city_selected(repo, archive, verified_maps)
        verified_visuals = verify_compact_visuals(repo, build, jar, names)
        verified_molt = verify_compact_molt(repo, build, jar)

        require(motions == expected, 'Bundled resources differ from the exact selected input profile/manifest')
        classes = production_classes(repo, build / 'classes/java/main')
        for path in classes:
            name = path.relative_to(build / 'classes/java/main').as_posix()
            require(name in names, f'Missing class: {name}')
            require(int.from_bytes(archive.read(name)[6:8], 'big') <= 61, f'Class requires newer than Java 17: {name}')
        # Forge changes Minecraft references during reobfuscation; class bytes therefore
        # differ from classes/java/main. Verify the packaged JAR against the reobf output.
        reobfuscated = build / 'reobfJarJar/output.jar'
        require(reobfuscated.is_file() and reobfuscated.read_bytes() == jar.read_bytes(),
                'Build and reobfuscate the Forge JAR before collecting a candidate')
        require('blacklight.refmap.json' in names, 'Missing Forge Mixin refmap')
        require(not any('/preview/' in name or '/gametest/' in name or name.startswith('blacklight/test/')
                        for name in names), 'Development harness leaked into JAR')
        shipped = {name[:-6].split('$', 1)[0] for name in names
                   if name.startswith('com/codex/blacklight/') and name.endswith('.class')}
        allowed = {path.relative_to(build / 'classes/java/main').as_posix()[:-6].split('$', 1)[0] for path in classes}
        require(shipped <= allowed,
                f'Unrecognized runtime classes or QA harness leaked into JAR: {sorted(shipped - allowed)}')
        verify_internal_closure({name: archive.read(name) for name in names if name.endswith('.class')})
        mixins = json.loads(archive.read('blacklight.mixins.json'))
        for name in mixins['mixins'] + mixins['client']:
            require((mixins['package'] + '.' + name).replace('.', '/') + '.class' in names, f'Missing mixin: {name}')
        for language in ('en_us', 'zh_cn'):
            json.loads(archive.read(f'assets/blacklight/lang/{language}.json'))
        resources = {}
        inactive = {}
        for resource_root in (repo / 'src/main/resources', repo / 'src/generated/resources'):
            for path in resource_root.rglob('*'):
                if not path.is_file() or path.suffix == '.bbmodel' or '.cache' in path.parts:
                    continue
                name = path.relative_to(resource_root).as_posix()
                if geographic_city and name.startswith(('data/blacklight/city/los_angeles_full/', 'data/blacklight/city/los_angeles_compact/')):
                    continue
                if name in {'data/blacklight/dimension/city_futian.json', 'data/blacklight/dimension/city_legacy.json'}:
                    require(name not in names, f'Legacy dimension unexpectedly shipped: {name}')
                    continue
                require(not path.is_symlink(), f'Production resource symlink needs explicit review: {name}')
                data = path.read_bytes()
                if name in RETIRED_RESOURCES or name == 'data/blacklight/recipes/military_fuel_can.json' or (
                        name.startswith('data/blacklight/loot_tables/') and name.endswith('.json')
                        and b'blacklight:military_fuel_can' in data):
                    require(name not in names, f'Inactive resource leaked into runtime: {name}')
                    require(name not in inactive or inactive[name] == digest(data), f'Conflicting inactive resource: {name}')
                    inactive[name] = digest(data)
                    continue
                require(name not in resources or resources[name] == digest(data), f'Conflicting production resource roots: {name}')
                resources[name] = digest(data)
                if name in verified_molt or name in verified_visuals or (name in verified_maps and name not in names):
                    continue  # Decoded from the final JAR and matched against the original input.
                require(archive.read(name) == data, f'Stale or missing production resource: {name}')
    docs = sorted(path for path in (repo / 'docs').rglob('*') if path.is_file())
    if args.directory_only:
        folder = args.output.resolve()
        installed = folder / 'mods' / jar.name
        dependency_name = f"geckolib-forge-{props['minecraft_version']}-{props['geckolib_version']}.jar"
        require(installed.is_file(), 'Missing main mod in the ordinary folder')
        require({path.name for path in (folder / 'mods').glob('*.jar')} == {jar.name, dependency_name},
                'Ordinary folder must contain exactly this mod and its GeckoLib dependency')
        require({path.resolve() for path in folder.rglob('*.jar')} == {installed.resolve(), (folder / 'mods' / dependency_name).resolve()},
                'Unexpected loose dependency or old JAR outside mods/')
        if not os.path.samefile(installed, jar):
            with installed.open('rb') as packed, jar.open('rb') as built:
                require(same_stream_content(packed, built), 'Ordinary-folder JAR differs from the verified build')
        for name in (*notices, 'README.md'):
            require((folder / name).read_bytes() == (repo / name).read_bytes(), f'Ordinary-folder document mismatch: {name}')
        for path in docs:
            require(not path.is_symlink(), f'Document symlink needs explicit review: {path}')
            require((folder / path.relative_to(repo)).read_bytes() == path.read_bytes(), f'Ordinary-folder document mismatch: {path.name}')
    else:
        with ZipFile(dist) as archive:
            require(len(set(archive.namelist())) == len(archive.namelist()), 'Duplicate distribution entries')
            require([name for name in archive.namelist() if name.endswith('.jar')] == ['mods/' + jar.name],
                    'Distribution must contain exactly this build, without dependencies or old JARs')
            with archive.open('mods/' + jar.name) as packed, jar.open('rb') as built:
                require(same_stream_content(packed, built), 'Distribution JAR mismatch')
            for name in (*notices, 'README.md'):
                require(archive.read(name) == (repo / name).read_bytes(), f'Distribution document mismatch: {name}')
            for path in docs:
                name = 'docs/' + path.relative_to(repo / 'docs').as_posix()
                require(not path.is_symlink(), f'Distribution document symlink needs explicit review: {name}')
                require(archive.read(name) == path.read_bytes(), f'Distribution document mismatch: {name}')
            require({name for name in archive.namelist() if name.startswith('docs/') and not name.endswith('/')}
                    == {'docs/' + path.relative_to(repo / 'docs').as_posix() for path in docs}, 'Distribution docs inventory mismatch')

    verified_sources = source_snapshot(repo, None, baseline)
    if args.verify_only:
        print(json.dumps({'profile': args.profile, 'version': version, 'motionFilesVerified': len(motions),
                          'logicalMapsVerified': len(verified_maps), 'compactVisualsVerified': len(verified_visuals),
                          'repositoryMotionFilesVerified': len(baseline), 'productionClassesVerified': len(classes),
                          'productionResourcesVerified': len(resources), 'inactiveResourcesVerified': inactive, 'sourceFilesVerified': len(verified_sources),
                          'distributionDocumentsVerified': len(docs) + len(notices) + 1,
                          'outputWritten': False}, ensure_ascii=False, indent=2))
        return

    output = (args.output or repo / 'release' / f'local-{version}-{args.profile}').resolve()
    existing_manifest = output / 'RELEASE-MANIFEST.json'
    if existing_manifest.is_file():
        previous = json.loads(existing_manifest.read_text(encoding='utf-8'))
        require(previous.get('profile') == args.profile, 'Use a separate output directory for each build profile')
    other_profile = 'bundled' if external else 'external-profile'
    require(not any(output.glob(f'{stem}-{other_profile}.*')), 'Output contains the other build profile; choose a separate directory')
    output.mkdir(parents=True, exist_ok=True)
    for path in (jar, dist):
        if path.resolve() != (output / path.name).resolve():
            shutil.copy2(path, output / path.name)
    source = output / f'{stem}-sources.zip'
    sources = source_snapshot(repo, source, baseline)
    require(sources == verified_sources, 'Source inputs changed during collection; rerun with a stable working tree')
    summary = {
        'name': props['mod_name'], 'author': mod['authors'], 'minecraft': props['minecraft_version'],
        'version': version, 'profile': args.profile, 'publicReleaseReady': False,
        'compiledClassesVerified': len(classes), 'bundledMotionFiles': len(motions), 'externalProfile': external,
        'productionResourcesVerified': len(resources), 'inactiveResourcesVerified': inactive, 'repositoryMotionFiles': len(baseline),
        'baseCommit': git(repo, 'rev-parse', 'HEAD').decode().strip(),
        'workingTreeChanged': bool(git(repo, 'status', '--porcelain', '--untracked-files=no').strip()),
        'sourceFiles': len(sources),
        'checks': ['reobfuscated-class identity and Java 17', 'metadata and author', 'license files', 'bundle isolation',
                   'mixin classes', 'language JSON', 'distribution identity', 'source snapshot'],
        'notPerformed': ['automated gameplay tests', 'dedicated-server or multiplayer acceptance', 'public upload'],
        'files': {path.name: digest(path.read_bytes()) for path in (jar, dist, source)},
        'bundledResourceHashes': motions,
    }
    (output / 'RELEASE-MANIFEST.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    (output / 'SHA256SUMS.txt').write_text(''.join(f'{sha}  {name}\n' for name, sha in summary['files'].items()), encoding='utf-8')
    print(json.dumps({key: value for key, value in summary.items() if key != 'bundledResourceHashes'}, ensure_ascii=False, indent=2))
    print(output)


if __name__ == '__main__':
    main()
