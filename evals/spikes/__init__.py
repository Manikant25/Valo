"""S1 feasibility spikes: LLM extraction (Spike A) and tool calling (Spike B).

Models run on desktop llama.cpp (llama-server over HTTP, stdlib urllib only),
greedy decoding, thinking off. Synthetic data only: the extraction set and
persona inboxes come from evals/fixtures, the tool questions from
evals/spikes/data/tool_eval_40.jsonl (built from evals/seeds/questions.jsonl).

  server.py         llama-server lifecycle, model registry, chat client
  normalise.py      printed amounts and dates -> paise and ISO (the model never converts)
  extraction.py     extraction prompt, few-shot pools, reply parsing, validator
  templates.py      template learning prototype (one verified extraction -> regex)
  tool_eval.py      tool prompt, money snapshot, tool schemas, reply parsing
  scoring.py        scorers (tested in evals/tests/test_spike_*.py)
  __main__.py       runner CLI: python -m evals.spikes --help

Results: evals/reports/s1/.
"""
