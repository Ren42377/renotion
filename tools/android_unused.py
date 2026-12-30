"""Report candidates for manual review. Dynamic dispatch and generated code can be invisible here."""

import collections
from pathlib import Path
import re

source_sets = ("main", "foss", "compat", "debug", "release", "compat32")
roots = [Path("shared/kotlin"), *(Path("android/src") / variant for variant in source_sets)]
tests = [Path("android/src/test"), Path("android/src/testFoss")]
names = collections.Counter()
declarations = []
token = re.compile(r"\b[A-Za-z_]\w*\b")
function = re.compile(r"^\s*(?:(?:internal|private|public|suspend|inline|tailrec|infix)\s+)*"
                      r"fun\s+(?:<[^>]+>\s*)?(?:[\w.<>?,* ]+\.)?(\w+)\s*\(")
other = re.compile(r"^(?:(?:internal|private|public|data|sealed|enum|const|inline)\s+)*"
                   r"(?:val|var|class|object|interface|typealias)\s+(\w+)\b")
ignored_imports = {"getValue", "setValue", "provideDelegate", "contains", "iterator", "get", "set",
                   "unaryMinus", "plus", "minus", "times", "div", "invoke", "compareTo", "rangeTo",
                   "rem", "component1", "component2", "component3", "component4"}

for root in roots + tests:
    for path in sorted(root.rglob("*.kt")):
        imports = []
        used = collections.Counter()
        for number, line in enumerate(path.read_text().splitlines(), 1):
            if line.startswith("import "):
                target = line.split()[-1].split(".")[-1]
                if target not in ignored_imports and target not in ("*", ""):
                    imports.append((number, target))
                if " as " in line:
                    names.update([line.split()[1].split(".")[-1]])
                continue
            if line.lstrip().startswith("//"):
                continue
            used.update(token.findall(line))
            if root in tests:
                continue
            match = function.match(line) or other.match(line)
            if match:
                declarations.append((path, number, match[1]))
        if root not in tests:
            for number, name in imports:
                if name not in used:
                    print(f"import {path}:{number} {name}")
        names.update(used)

for pattern in ("**/*.xml", "**/*.cpp", "**/*.c", "**/*.h"):
    for path in Path("android/src" if pattern.endswith("xml") else "shared/cpp").glob(pattern):
        names.update(token.findall(path.read_text(errors="replace")))

for path, number, name in declarations:
    if names[name] == 1:
        print(f"declaration {path}:{number} {name}")
