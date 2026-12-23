# Deployment

How to put MealMind on the internet with one command: one AWS server made by Terraform, Docker Compose, a free DuckDNS name, automatic HTTPS.

```
browser ──HTTPS──▶ web (Caddy: built pages, passes /api on) ──▶ backend ──▶ ai-service ──▶ OpenAI
                   the only open ports: 80 and 443                └──▶ mysql
```

## 1. Design

| Decision | Why |
|---|---|
| One server with Docker Compose | The same tool as in development, and one person can explain and repair it. Kubernetes or ECS would add parts this traffic does not need |
| Terraform for everything in AWS | The network, the firewall and the permissions are code that can be reviewed, tested and deleted completely. Nothing is clicked together |
| `docker-compose.prod.yml` is a file of its own | Compose merges port lists, so an addition to `docker-compose.yml` would keep the development ports open |
| Only `web` has ports | The backend, ai-service and MySQL cannot be reached from outside, whatever their own checks do |
| Three networks | Caddy reaches only the backend. ai-service cannot reach MySQL. MySQL has no way out |
| `/internal/**` is a 404 in Caddy | It is meant for ai-service only. The service token is still checked behind it |
| No SSH | Port 22 is closed and there is no key file to lose. A shell opens in the AWS console (Session Manager) with your AWS sign-in |
| No secret in Terraform | Variables end up in the state file as plain text. The OpenAI key and the DuckDNS token go straight into SSM Parameter Store, encrypted. The server makes its database passwords itself |
| Few permissions for the server | It reads only `/mealmind/prod/*` and writes only its own backups. The containers cannot reach these permissions |
| The server sets its own DNS name | At every boot. At every shutdown it points the name at `127.0.0.1`, because the old address goes to another AWS customer, who could then show a false login page |
| An apply never replaces the server | The database is on its disk. A newer Ubuntu image or an edited first-boot script is ignored until you replace the server on purpose |
| Low AI budgets | Anybody can register. $0.10 per day for everybody together is at most about $3 per month |
| Updates by hand | Automatic deployment would let GitHub act in the AWS account. One command is enough here |

The containers run without root where that is possible, cannot gain new privileges, and have memory limits that add up to 1.6 GB.

| Folder | What it is |
|---|---|
| [`infra/`](../infra) | Terraform: network, server, permissions, backup bucket, budget alerts, and tests that need no AWS account |
| [`deploy/aws/`](../deploy/aws) | `up.ps1`, `run.ps1` and `down.ps1` for your computer; `server/mealmind.sh` runs on the server |
| [`deploy/`](../deploy) | Works on any server with Docker: Caddyfile, secrets, backup, restore, smoke test |

## 2. What it costs

Region Stockholm (`eu-north-1`), checked in December 2026. Look at the prices in the console before you start.

| | Per month |
|---|---|
| `t3.small` (2 GB), about $0.0216 per hour ([price comparison site](https://www.doit.com/compute/spot/eu-north-1/t3.small)) | about $16 |
| Public IPv4 address, $0.005 per hour ([AWS](https://aws.amazon.com/vpc/pricing/)) | about $4 |
| 20 GB disk (estimate) | about $2 |
| Backups, secrets, budget alerts, DuckDNS, the certificate | cents or nothing |
| OpenAI, at the daily cap every day | at most about $3 |

That is less than $1 per day, and `down.ps1` stops all of it. So the site can also exist only for the days when somebody looks at it.

With the **free plan** of a new account AWS uses up credits and does not charge you, but the plan ends after 6 months or when the credits are used up, and then the server stops ([AWS](https://aws.amazon.com/free/free-tier-faqs/)). Other projects in the same account use the same credits. Terraform also sets up e-mails at 50, 80 and 100 % of $10 per month; they count the whole account and only warn.

## 3. Before the first time

1. **The name.** Open <https://www.duckdns.org>, sign in with one of the offered accounts, type a name under *domains*, for example `mealmind-app`, and click *add domain*. Leave the address as it is; the server sets it. The *token* on that page is a password for your names: `up.ps1` asks for it, and it belongs nowhere else.
2. **Tools.** Terraform 1.7 or later and AWS CLI 2.32 or later (`terraform version`, `aws --version`).
3. **The AWS sign-in.** `aws login --profile NAME` opens the browser and gives this computer access for a few hours; no permanent key is stored. `up.ps1` starts it when needed. Turn on MFA for the account.
4. **The region.** Some new AWS accounts offer only a few regions. The list at the top right of the console shows yours.
5. **An OpenAI key of its own** for the server, in a project with a monthly budget (OpenAI dashboard, *Limits*). Then it can be withdrawn without touching your development key.
6. **The code must be on `main`** on GitHub, because the server gets it from there.

## 4. Put it online

In PowerShell, in the project folder:

```powershell
powershell -ExecutionPolicy Bypass -File deploy\aws\up.ps1
```

1. The first time it asks for the AWS profile, the region, the name and your e-mail address, and saves them in `infra/terraform.tfvars` (git-ignored).
2. It asks for the DuckDNS token and the OpenAI key without showing them. The token is tried at once, so a typing mistake shows up here.
3. Terraform lists what it will create. **Nothing exists and nothing costs money until you type `yes`.**
4. It waits until the site answers. The first boot installs Docker and builds all images, which takes several minutes.
5. It runs [`deploy/smoke-test.sh`](../deploy/smoke-test.sh) from your computer, because only that shows what the internet sees. The last lines are `All checks passed.` and the address.

Then open the site, create an account and send one message. This one costs about $0.003.

Running `up.ps1` again is safe: it asks only for what is missing and changes only what differs.

## 5. Take it offline

```powershell
powershell -ExecutionPolicy Bypass -File deploy\aws\down.ps1
```

It makes a last backup, downloads it into `backups/`, and after your `yes` Terraform deletes everything it created, **also the database and the backups in AWS**. If the backup fails, nothing is deleted; `-SkipBackup` is for a server that never worked.

The two secrets stay in AWS for the next time, which is free. To delete them too, use your profile and region:

```powershell
aws ssm delete-parameters --names /mealmind/prod/DUCKDNS_TOKEN /mealmind/prod/OPENAI_API_KEY --profile careplan --region eu-north-1
```

**The state file:** `infra/terraform.tfstate` is how Terraform knows what it created. It is only on your computer. Do not delete it while the site exists, or you have to find and delete everything in the console.

## 6. Running it

From your computer: `powershell -ExecutionPolicy Bypass -File deploy\aws\run.ps1 COMMAND`. In a shell on the server: `sudo mealmind COMMAND`. The shell opens in the browser; `terraform -chdir=infra output shell_in_browser` prints the link.

| Task | Command |
|---|---|
| Newest code from GitHub | `update`. If the build fails, the old version keeps running. Otherwise the site is away for about a minute |
| The containers | `status` |
| Logs | `logs backend` (or `web`, `ai-service`, `mysql`) |
| AI spending today | `spend` |
| Backup now | `backup`. It also runs every night at 02:00 UTC |
| Restore | `restore FILE`, only in the shell because it asks first. Everything stored later is lost |
| A new OpenAI key | `up.ps1 -NewSecrets`, then `run.ps1 start` |
| Free disk space | In the shell: `sudo docker builder prune` |
| Switch the agent off | In the shell: `MEALMIND_AGENT_ENABLED=false` in `/opt/mealmind/.env.prod`, then `sudo mealmind start` |

The bucket keeps each backup for 30 days, the server the newest 14. They contain emails, password hashes and messages; `backups/` is git-ignored. The paused questions and the spending of the day are not in them; nothing important is lost with that.

**An old backup on a new server:** copy the file into the new bucket, then run `sudo mealmind restore FILE` in the shell. Everybody has to log in again, because the new server has new secrets.

```powershell
aws s3 cp backups\mealmind-20260101-020000.sql.gz "s3://$(terraform -chdir=infra output -raw backup_bucket)/backups/" --profile careplan --region eu-north-1
```

**Another name or a new server on purpose:** the name is read at the first boot only. Make a backup, change `infra/terraform.tfvars`, then `terraform -chdir=infra apply "-replace=aws_instance.app"`. This deletes the old database.

**Never run `docker compose down -v` on the server:** it deletes the database and the certificates.

## 7. When something goes wrong

| What you see | Likely cause |
|---|---|
| `AccessDenied` or "not authorized" from `up.ps1` | The region is not offered to your account, or the wrong profile. Check both in `infra/terraform.tfvars` |
| `InvalidInstanceId` from `run.ps1` | The server is stopped, or still in the first minutes of its first boot |
| `up.ps1` waits and gives up | The first boot failed. Open the shell in the browser: `sudo tail -n 50 /var/log/cloud-init-output.log`. After fixing the cause: `sudo mealmind start` |
| The name leads to `127.0.0.1` or to an old address | `run.ps1 dns` sets it again. If DuckDNS refuses, the token changed: `up.ps1 -NewSecrets` first |
| A certificate error | `logs web`. Caddy needs a name that already leads to the server, and tries again by itself. Let's Encrypt gives the same name only 5 certificates in 7 days, so do not run `down.ps1` and `up.ps1` again and again |
| 502 | The backend is not up: `status`, then `logs backend` |
| "Access denied for user 'mealmind'" in the backend log | `.env.prod` was made again while the old database still exists. Its passwords are fixed at the first start; put the old file back |
| "run deploy/init-env.sh first" | `.env.prod` is missing. `sudo mealmind start` makes it |
| A container restarts again and again, `OOMKilled` in `docker inspect` | Not enough memory. Check the swap with `free -h`, or set a larger `instance_type` in `infra/terraform.tfvars` |
| "The AI agent was unavailable" in the chat | The key is missing or wrong: `logs ai-service`. The rules keep answering |

## 8. Known limitations

- One server: when it is down, the site is down. An update also interrupts it for a moment.
- No monitoring or alarm, except for the cost. The smoke test runs only when `up.ps1` or somebody starts it.
- The Terraform state is a file on one computer. For a team it would belong in S3 with locking.
- Rate limits are in memory and start again after a restart.
- Emails are not verified, so anybody can register. The daily budgets are what limits the damage.
