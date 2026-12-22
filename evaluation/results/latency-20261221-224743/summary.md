# Latency, arm A vs arm C (20261221-224743)

Model `gpt-4o-mini`, agent prompt v6, 60 pairs run one at a time after a warm-up pair, spend $0.2637. Synthetic data.

Measured: the model calls plus the in-process tools and verifier. Not measured: the Java backend, MySQL, HTTP between the services, the browser.

| arm | counted runs | p50 (95% CI) | p95 (95% CI) | max | over 30 s | left out (waited / error) |
|---|---|---|---|---|---|---|
| A | 60 of 60 | 3.7 s (3.4-4.1) | 5.2 s (4.9-5.3) | 5.5 s | 0 | 0 / 0 |
| C | 60 of 60 | 12.4 s (11.6-14.2) | 21.5 s (19.3-23.1) | 24.0 s | 0 | 0 / 0 |

With about 60 runs per arm, p95 rests on the slowest 3 or so runs; its interval is wide for that reason.
ai-service stops an agent run after 30 s (agent_deadline_s), before the Java backend's 35 s read timeout.
