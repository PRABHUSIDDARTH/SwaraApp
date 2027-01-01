#!/usr/bin/env bash
# Packs this folder into a private notebook and starts it.
#   push.sh all|train [--cpu] [--smoke]   everything in one notebook / train on the data notebooks' outputs
#   push.sh speech                        only the speech and songs notebook
#   push.sh data                          five CPU notebooks: speech and songs, plus the clips in four parts
set -euo pipefail
cd "$(dirname "$0")/.."
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
tar czf "$W/p.tgz" --exclude=__pycache__ wakeword configs
push() {  # <name> <stage> <gpu 0|1> <smoke 0|1> <source notebooks...>
  rm -rf "$W/k"; mkdir "$W/k"
  python3 - "$W" "$@" <<'PY'
import base64, json, sys
w, name, stage, gpu, smoke, *sources = sys.argv[1:]
code = open("kaggle/run.py").read()
code = code.replace('PAYLOAD = ""', f'PAYLOAD = "{base64.b64encode(open(w + "/p.tgz", "rb").read()).decode()}"', 1)
code = code.replace('STAGE = "all"', f'STAGE = "{stage}"', 1)
if smoke == "1":
    code = code.replace("SMOKE = False", "SMOKE = True", 1)
open(w + "/k/run.py", "w").write(code)
json.dump({"id": "prabhusiddarthav/" + name, "title": name, "code_file": "run.py", "language": "python",
           "kernel_type": "script", "is_private": True, "enable_gpu": gpu == "1", "enable_internet": True,
           "dataset_sources": [], "competition_sources": [],
           "kernel_sources": ["prabhusiddarthav/" + s for s in sources]},
          open(w + "/k/kernel-metadata.json", "w"))
PY
  local acc=(); [ "$3" = 1 ] && acc=(--accelerator NvidiaTeslaT4)
  "${KAGGLE:-kaggle}" kernels push -p "$W/k" "${acc[@]}"
}
songs=(korokae-prep-vocals korokae-prep-accomp)
data=(swara-wakeword-dspeech swara-wakeword-d0 swara-wakeword-d1 swara-wakeword-d2 swara-wakeword-d3)
gpu=1; smoke=0; suffix=
[[ "$*" == *--cpu* ]] && { gpu=0; suffix=-cpu; }
[[ "$*" == *--smoke* ]] && { smoke=1; suffix=-smoke$suffix; }
case "${1:-}" in
  all) push "swara-wakeword$suffix" all $gpu $smoke "${songs[@]}" ;;
  train) push "swara-wakeword-train$suffix" train $gpu $smoke "${data[@]}" ;;
  speech) push swara-wakeword-dspeech speech 0 0 "${songs[@]}" ;;
  data)
    push swara-wakeword-dspeech speech 0 0 "${songs[@]}"
    for k in 0 1 2 3; do push "swara-wakeword-d$k" "synth $k 4" 0 0; done ;;
  *) sed -n '2,6p' "$0"; exit 2 ;;
esac
