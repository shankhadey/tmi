# Generating Scio synthetic data with Opus (offline, no API key)

Inputs: `scio_opus_prompts.zip`, in this same folder. It contains:

- `prompts_out/ele/`: 378 prompts that write long enterprise reasoning scenarios in before/after pairs, 6 scenarios each, about 2,270 scenarios in all. These are the most valuable, so run them first.
- `prompts_out/general/`: 1,860 prompts that write short classification tasks across 60 domains and 30 decision types, 30 tasks each, about 56k tasks in all.
- `requests.jsonl` in each folder, ready for the Batches API if you ever have a key.
- `scripts/run_offline.sh`, `scripts/validate_synth.py` and `docs/SYNTHETIC_DATA.md`, the full reference.

None of the prompts contain your chats, names or employer material.

## Steps (on a Mac with Claude Code installed and logged in)

```bash
cd ~/scio                                # your clone of shankhadey/scio (git pull first)
unzip ~/Downloads/scio_opus_prompts.zip  # creates prompts_out/ (gitignored)

# 1. Quality check: 5 prompts first, then send me the output to read
bash scripts/run_offline.sh prompts_out/ele incoming/ele 5

# 2. Full ELE set (resumable: rerun the same command after a usage limit)
bash scripts/run_offline.sh prompts_out/ele incoming/ele

# 3. General set, in chunks of a few hundred per sitting
bash scripts/run_offline.sh prompts_out/general incoming/general 300
```

- It uses Opus by default. Set `SCIO_GEN_MODEL=opus` to be sure.
- Prompts that are already done get skipped, so stopping and restarting the run is safe.
- A usage limit causes a short back-off and a retry. If it keeps failing, wait for the reset and run the same command again.
- To run both Macs at once, split by folder: Mac 1 takes `ele`, Mac 2 takes `general`. Don't point both at the same folder.

## Optional: validate it yourself

```bash
python scripts/validate_synth.py incoming/ele/*.jsonl --out data/synth_ele.jsonl --ele_dir ../ele
python scripts/validate_synth.py incoming/general/*.jsonl --out data/synth_general.jsonl
```

## Send it back

Zip `incoming/` and put it in a Google Drive folder, then send me the link. If you haven't validated it, the raw replies are fine; I'll run validation here.

## Want more volume?

Every rerender draws fresh style examples and facets:

```bash
python scripts/render_prompts.py ele --ele_dir ../ele --out prompts_out/ele2 --n 6 --repeat 5
python scripts/render_prompts.py general --out prompts_out/general2 --n 30 --repeat 3
```
