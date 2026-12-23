"""Merges an `mlx_lm.lora` adapter into the original Hugging Face checkpoint (#42).

    python -m evals.training.merge_lora --base ~/.cache/valo-models/hf/gemma-4-E2B-it \\
        --adapter ~/.cache/valo-training/runs/smoke/adapter --out ~/.cache/valo-training/runs/smoke/merged

Why not `mlx_lm.fuse`: MLX loads Gemma 4 as text only (it drops the vision and audio towers) and
saves MLX tensor names, so the fused folder is not the checkpoint llama.cpp's converter or the
LiteRT converter expect. Here every tensor of the original file is copied, and each LoRA layer's
weight gets `W + scale * (A @ B).T` (MLX's LoRALinear: `y = x W.T + scale * (x A) B`), computed in
float32 and stored back in the original dtype. The result is the original checkpoint with
changed text-decoder weights: same names, shapes, config and tokenizer.

Needs `mlx` (requirements-train.txt); runs on Apple Silicon.
"""

from __future__ import annotations

import argparse
import json
import re
import shutil
import sys
from pathlib import Path

LORA_KEY = re.compile(r"^language_model\.model\.(layers\.\d+\..+)\.lora_([ab])$")


def hf_name(mlx_module: str) -> str:
    """`layers.3.self_attn.q_proj` (inside MLX's language model) -> the HF weight name."""
    return f"model.language_model.{mlx_module}.weight"


def pairs(adapter: dict) -> dict[str, tuple]:
    """HF weight name -> (lora_a, lora_b) from an adapter's tensors."""
    found: dict[str, dict] = {}
    for key, value in adapter.items():
        m = LORA_KEY.match(key)
        if not m:
            raise ValueError(f"unexpected adapter tensor {key}")
        found.setdefault(hf_name(m.group(1)), {})[m.group(2)] = value
    missing = [k for k, v in found.items() if set(v) != {"a", "b"}]
    if missing:
        raise ValueError(f"adapter is missing lora_a or lora_b for {missing[:3]}")
    return {k: (v["a"], v["b"]) for k, v in found.items()}


def main(argv: list[str] | None = None) -> int:
    import mlx.core as mx

    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--base", type=Path, required=True, help="the HF checkpoint folder (model.safetensors, config)")
    ap.add_argument("--adapter", type=Path, required=True, help="mlx_lm.lora's --adapter-path")
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args(argv)

    config = json.loads((args.adapter / "adapter_config.json").read_text())
    if config.get("fine_tune_type", "lora") != "lora":
        raise SystemExit("only plain LoRA adapters merge here")
    scale = float(config["lora_parameters"]["scale"])
    lora = pairs(mx.load(str(args.adapter / "adapters.safetensors")))
    weights, metadata = mx.load(str(args.base / "model.safetensors"), return_metadata=True)
    unknown = sorted(set(lora) - set(weights))
    if unknown:
        raise SystemExit(f"adapter layers not in the base checkpoint: {unknown[:3]}")
    merged = dict(weights)
    biggest = 0.0
    for name, (a, b) in sorted(lora.items()):
        w = weights[name]
        delta = (scale * (a.astype(mx.float32) @ b.astype(mx.float32))).T
        if delta.shape != w.shape:
            raise SystemExit(f"{name}: delta {delta.shape} vs weight {w.shape}")
        merged[name] = (w.astype(mx.float32) + delta).astype(w.dtype)
        biggest = max(biggest, mx.abs(delta).max().item())
    args.out.mkdir(parents=True, exist_ok=True)
    mx.save_safetensors(str(args.out / "model.safetensors"), merged, metadata=metadata or {"format": "pt"})
    for f in args.base.iterdir():
        if f.is_file() and f.name != "model.safetensors" and not f.name.startswith("."):
            shutil.copy2(f, args.out / f.name)
    (args.out / "merge_info.json").write_text(json.dumps({
        "base": str(args.base), "adapter": str(args.adapter), "scale": scale, "layers_merged": len(lora),
        "max_abs_delta": biggest, "tensors": len(merged),
    }, indent=1) + "\n")
    print(f"merged {len(lora)} LoRA layers (scale {scale}, max |delta| {biggest:.4g}) into {len(merged)} tensors "
          f"-> {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
