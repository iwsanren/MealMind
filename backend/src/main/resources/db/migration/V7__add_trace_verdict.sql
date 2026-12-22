-- A human verdict on a stored agent run, in the words of the offline evaluation (evaluation/harness.py), so a labeled
-- real run can be exported as an evaluation case. All columns are NULL until somebody labels the trace.
--   verdict           GOOD | BAD | UNSAFE
--   failure_reasons   JSON array: hard_violation, claim_fail, hallucinated_dish (UNSAFE);
--                     false_no_match, no_answer, other (BAD); [] for GOOD
--   true_constraints  JSON object with what the user really asked for. NULL = not confirmed by a person, not exported
--   expected_outcome  MEAL | NO_MATCH | REFUSE: the right kind of answer
-- labeled_by, labeled_at and label_note are shared with the older label. expected_intent, expected_slots and
-- expected_clarify_action belong to a design that was never built; nothing new should use them.
ALTER TABLE diet_request_trace
    ADD COLUMN verdict          VARCHAR(16) NULL DEFAULT NULL AFTER expected_clarify_action,
    ADD COLUMN failure_reasons  JSON        NULL AFTER verdict,
    ADD COLUMN true_constraints JSON        NULL AFTER failure_reasons,
    ADD COLUMN expected_outcome VARCHAR(16) NULL DEFAULT NULL AFTER true_constraints;
