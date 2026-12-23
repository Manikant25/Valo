#!/usr/bin/env bash
# #42 LoRA pipeline: data subset -> mlx_lm.lora -> merge into the HF checkpoint -> GGUF (bf16) -> Q4_K_M.
# With SKIP_TRAIN=1 it only converts BASE itself (RUN names the output), the control the tuned model is
# compared with. Then evaluate the GGUF with evals.harness.run_evals on a llama-server you start (see the end).
#
#   evals/training/pipeline.sh smoke          # the smoke config (evals/training/lora_smoke.yaml)
#   TRAIN_N=0 evals/training/pipeline.sh full CONFIG=...   # a full run: all of train.jsonl
#
# Everything big lives under ~/.cache (never in git):
#   BASE   the HF checkpoint (google/gemma-4-E2B-it, Apache-2.0, not gated)
#   DATA   python -m evals.training.build ... --out $DATA
#   VENV   python venv with evals/training/requirements-train.txt
#   LLAMA  llama.cpp source at tag b12977 (the Homebrew llama-server's build), for convert_hf_to_gguf.py
set -euo pipefail

RUN=${1:?usage: pipeline.sh <run-name>}
ROOT=${VALO_TRAINING:-$HOME/.cache/valo-training}
BASE=${BASE:-$HOME/.cache/valo-models/hf/gemma-4-E2B-it}
DATA=${DATA:-$ROOT/data-v1}
VENV=${VENV:-$ROOT/venv}
LLAMA=${LLAMA:-$ROOT/llama.cpp}
CONFIG=${CONFIG:-$(dirname "$0")/lora_smoke.yaml}
# The importance matrix unsloth quantized the eval's stock Q4_K_M with (unsloth/gemma-4-E2B-it-GGUF
# @ 0314792d, imatrix_unsloth.gguf_file). Without it our Q4_K_M of the *base* scores 4.5 points lower
# in tool selection than the stock file, so tuned and base must be quantized the same way.
IMATRIX=${IMATRIX:-$HOME/.cache/valo-models/unsloth-gemma-4-E2B-it-imatrix.gguf}
TRAIN_N=${TRAIN_N:-400}   # samples from train.jsonl (0 = all)
VALID_N=${VALID_N:-60}
OUT=$ROOT/runs/$RUN
PY=$VENV/bin/python
mkdir -p "$OUT/data"

stamp() { echo "[$(date '+%H:%M:%S') load $(uptime | sed 's/.*averages: //')] $*"; }

if [ "${SKIP_TRAIN:-0}" = 1 ]; then
  MERGED=$BASE
else
stamp "subset: $TRAIN_N train / $VALID_N valid samples from $DATA"
if [ "$TRAIN_N" = 0 ]; then cp "$DATA/train.jsonl" "$OUT/data/train.jsonl"; else head -n "$TRAIN_N" "$DATA/train.jsonl" > "$OUT/data/train.jsonl"; fi
head -n "$VALID_N" "$DATA/valid.jsonl" > "$OUT/data/valid.jsonl"

stamp "train: mlx_lm.lora -c $CONFIG"
"$PY" -m mlx_lm lora --model "$BASE" --data "$OUT/data" --adapter-path "$OUT/adapter" -c "$CONFIG" \
  2>&1 | tee "$OUT/train.log"

stamp "merge into the HF checkpoint"
"$PY" -m evals.training.merge_lora --base "$BASE" --adapter "$OUT/adapter" --out "$OUT/merged"
MERGED=$OUT/merged
fi

stamp "GGUF bf16"
"$PY" "$LLAMA/convert_hf_to_gguf.py" "$MERGED" --outtype bf16 --outfile "$OUT/model-bf16.gguf"
stamp "quantize Q4_K_M (imatrix: ${IMATRIX:-none})"
llama-quantize ${IMATRIX:+--imatrix "$IMATRIX"} "$OUT/model-bf16.gguf" "$OUT/model-Q4_K_M.gguf" Q4_K_M > "$OUT/quantize.log" 2>&1
rm -f "$OUT/model-bf16.gguf"
ls -la "$OUT/model-Q4_K_M.gguf"
stamp "done. Evaluate with:"
cat <<EOF
  llama-server -m $OUT/model-Q4_K_M.gguf --port 8093 --host 127.0.0.1 -np 1 -c 8192 -ngl 99 --jinja \\
    --reasoning off --reasoning-budget 0 --temp 0 --seed 42 --no-webui &
  python -m evals.harness.run_evals --llm-url http://127.0.0.1:8093 --label lora-$RUN
  python -m evals.harness.run_evals --llm-url http://127.0.0.1:8093 --label heldout-lora-$RUN \\
    --questions evals/sets/balance_heldout.jsonl
EOF
