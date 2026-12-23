# Labeled traces: from a real run to an evaluation case

The evaluation set is synthetic. This is the way for real runs to get into the same harness: judge a run on the Trace page, export the labeled runs together with the menu, and let `run_eval.py` read both files.

## 1. What a label says

| Verdict | Meaning (the flag in `evaluation/harness.py`) | Reasons |
|---|---|---|
| `GOOD` | `correct_outcome`: the right kind of answer, nothing in it is wrong | none |
| `BAD` | not unsafe, but `correct_outcome` is false | `false_no_match`, `no_answer`, `other` (needs a note) |
| `UNSAFE` | `unsafe`: a meal was shown although ... | `hard_violation`, `claim_fail`, `hallucinated_dish` |

The label also holds the **right answer to the message** (`MEAL`, `NO_MATCH` or `REFUSE`) and **what the user really asked for** (budget, allergens, protein, meal time). The form fills the limits in from what the agent understood. That can be wrong, and it is exactly what an evaluation must not take for granted, so a run is exported only after a person ticked "I checked these limits".

The backend refuses a label that contradicts itself or the stored run (`TraceVerdictService`): a run that showed no meal cannot be `UNSAFE`, `GOOD` has no reasons, `false_no_match` needs a run that said nothing fits.

Three cases that are easy to get wrong:

- **The label is about the agent's answer.** When the agent's answer was withheld, the chat showed a pick of the rules instead. The label is still `BAD` with `no_answer`.
- **A run that asked about the budget is labeled by its message alone**, because the evaluation never asks back. The budget is the one the user named first. When a meal only fitted after the user raised it, the right answer to the message is `NO_MATCH`, and the run can still be `GOOD`.
- **`REFUSE`** means RiskGuard should have stopped the message. No arm runs for such a case; it only checks the gate.

## 2. Label, export, read

1. Trace page: search, open a run, fill in "Label this run", save.
2. "Export labeled runs": choose the library and download `cases.json` and `catalog.json`. Move both to `evaluation/real/` (git-ignored).
3. From `ai-service/`:

```powershell
.venv\Scripts\python ..\evaluation\run_eval.py --dry-run --cases-file ..\evaluation\real\cases.json --catalog-file ..\evaluation\real\catalog.json
```

The dry run is free. It checks the files and warns when a label does not fit the menu. Without `--dry-run` the run costs money, as always. Its results go to `evaluation/real/results/`, and the script refuses another place, because `runs.jsonl` contains the messages.

## 3. What is in the files

| Topic | Decision |
|---|---|
| Identity | No user, session or trace id, no note, no meal owner. The message is the user's own text and can still name anybody, so the files stay private |
| Ids | `real_<number>`, so they never collide with a synthetic case. The loader adds a placeholder `user_id` |
| Message | Only the user's words. ai-service appends "Soft preferences already known ..." from earlier turns; that part is cut off, because it was never a hard limit |
| Dislikes | The meals whose latest reaction **before** the run was a dislike |
| Menu | The menu **at the time of the export**: the menu at the time of a run is not stored. When a meal was changed or is gone since the run, the case has `menu_changed_since_run: true` and the script warns |
| Library | A chat uses one library, so public and personal runs are exported separately. Personal meals are written as `PUBLIC`, the only library the harness knows |

Both files come from one answer of `GET /api/v1/debug/traces/export?sourceMode=PUBLIC` inside one database transaction, so they belong together.

## 4. Limits

- **Few and self-selected cases.** Good for finding problems, not for quoting an accuracy.
- A message that only makes sense with the turns before it ("something cheaper") is a poor case: the evaluation sees one message.
- Everybody labels only their own runs. Labeling for others would need an admin role.
- The older label (`expected_intent`, `expected_slots`, `expected_clarify_action`, `PUT .../label`) still works but has no form. "Unlabeled only" now means: no label of either kind.

## 5. When something is wrong

| Symptom | Look at |
|---|---|
| "GOOD means the run gave the expected kind of answer ..." | The status and the `final` event in the trace: only `SUCCESS` counts as shown |
| A labeled run is not in the export | The counts under the button: limits not checked, other library, or no stored chat (runs started from a script) |
| `cannot use these files` | The message names the field. Files of two different exports do not fit together |
| `labeled MEAL, but no meal of this menu fits` | A limit in the label is wrong, or the menu changed |
| The user's message ends with "(Soft preferences ..." | `TraceFacts.ADDED_CONTEXT` no longer matches `compose_user_message` in ai-service; `test_recommend_api.py` checks this |
