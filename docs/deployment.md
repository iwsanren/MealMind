# Deployment

How to put MealMind on the internet: one AWS server, Docker Compose, a free DuckDNS name, automatic HTTPS.

```
browser ──HTTPS──▶ web (Caddy: built pages, passes /api on) ──▶ backend ──▶ ai-service ──▶ OpenAI
                   the only open ports: 80 and 443                └──▶ mysql
```

## 1. Design

| Decision | Why |
|---|---|
| One server with Docker Compose | The same tool as in development, and one person can explain and repair it. Kubernetes or ECS would add parts this traffic does not need |
| `docker-compose.prod.yml` is a file of its own | Compose merges port lists, so an addition to `docker-compose.yml` would keep the development ports open |
| Only `web` has ports | The backend, ai-service and MySQL cannot be reached from outside, whatever their own checks do |
| Three networks | Caddy reaches only the backend. ai-service cannot reach MySQL. MySQL has no way out |
| `/internal/**` is a 404 in Caddy | It is meant for ai-service only. The service token is still checked behind it |
| Secrets are made on the server | `deploy/init-env.sh` writes random values into `.env.prod`, readable only by you, and prints none of them |
| Low AI budgets | Anybody can register. $0.10 per day for everybody together is at most about $3 per month |
| Updates by hand | Automatic deployment would need a key to the server inside GitHub. Two commands are enough here |

The containers run without root where that is possible, cannot gain new privileges, and have memory limits that add up to 1.6 GB.

## 2. What it costs

Region Ireland (`eu-west-1`), checked in December 2026. Look at the prices in the console before you start.

| | Per month |
|---|---|
| `t3.small` (2 GB), about $0.0228 per hour (from a price comparison site) | about $17 |
| Public IPv4 address, $0.005 per hour ([AWS](https://aws.amazon.com/vpc/pricing/)) | about $4 |
| 20 GB disk | about $2 |
| DuckDNS and the certificate | $0 |
| OpenAI, at the daily cap every day | at most about $3 |

New AWS accounts get $100 in credits and can earn $100 more. With the **free plan** AWS does not charge you, but it ends after 6 months or when the credits are used up, and then the server stops ([AWS](https://aws.amazon.com/free/free-tier-faqs/)). So $100 lasts about four months. Save a backup (section 6) before that.

**To stop all costs:** terminate the instance **and** release the Elastic IP. An address without a server costs the same.

## 3. The free name (DuckDNS)

1. Open <https://www.duckdns.org> and sign in with one of the offered accounts.
2. Under *domains* type a name, for example `mealmind-app`, and click *add domain*. If it is taken, try `mealmind-demo`.
3. Leave the address as it is for now. Section 4 gives you the right one.

The *token* on that page is a password for your names: do not share it or put it into the repository. This setup does not need it, because the server keeps its address.

## 4. The server (AWS console)

1. Create the account at <https://aws.amazon.com/free>. Choose the free plan. Turn on MFA for the root user (*Security credentials*).
2. *Billing and Cost Management, Budgets, Create budget*: use the template *Monthly cost budget*, 10 USD, with your email.
3. Top right, choose the region **Europe (Ireland)**.
4. *EC2, Launch instance*:

   | Field | Value |
   |---|---|
   | Name | `mealmind` |
   | Image | Ubuntu Server 24.04 LTS, 64-bit (x86) |
   | Instance type | `t3.small` |
   | Key pair | *Create new key pair*, name `mealmind`, ED25519, `.pem`. The file is downloaded once; keep it, never commit it |
   | Network settings, *Edit* | SSH from *My IP*; add HTTP from *Anywhere*; add HTTPS from *Anywhere* |
   | Storage | 20 GiB, gp3 |

5. *EC2, Elastic IPs, Allocate*, then *Actions, Associate* and choose the instance. Write the address down.
6. On DuckDNS put this address into *current ip* of your name and click *update ip*.
7. On your computer, check that the name leads to the address (it can take a minute):

   ```powershell
   nslookup mealmind-app.duckdns.org
   ```

## 5. Install

Connect from PowerShell. The first line allows only you to read the key; without it ssh refuses the file.

```powershell
icacls $HOME\Downloads\mealmind.pem /inheritance:r /grant:r "$($env:USERNAME):R"
```

```powershell
ssh -i $HOME\Downloads\mealmind.pem ubuntu@mealmind-app.duckdns.org
```

Everything below runs **on the server**.

```bash
# 1. Docker, and swap space: building needs more than 2 GB for a moment
sudo apt-get update && sudo apt-get install -y docker.io docker-compose-v2 docker-buildx
sudo usermod -aG docker ubuntu
sudo fallocate -l 4G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
exit      # and connect again, so that the docker group counts
```

```bash
# 2. The code and the secrets
git clone https://github.com/iwsanren/MealMind.git && cd MealMind
bash deploy/init-env.sh mealmind-app.duckdns.org
nano .env.prod      # fill in OPENAI_API_KEY, then Ctrl+O, Enter, Ctrl+X
```

Use an OpenAI key of its own for the server, in a project with a monthly budget (OpenAI dashboard, *Limits*). Then it can be withdrawn without touching your development key.

```bash
# 3. Build and start. The first time takes several minutes
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build
docker compose -f docker-compose.prod.yml --env-file .env.prod ps
```

Check it **from your own computer** (Git Bash), because only that shows what the internet sees:

```bash
bash deploy/smoke-test.sh https://mealmind-app.duckdns.org --ports
```

It ends with `All checks passed.` Then open the site, create an account and send one message. This one costs about $0.003.

## 6. Running it

All commands in the project folder on the server. This saves typing: `alias prod='docker compose -f docker-compose.prod.yml --env-file .env.prod'`

| Task | Command |
|---|---|
| Update | `git pull`, then `prod up -d --build`. The site is away for about a minute |
| Logs | `prod logs --tail 100 backend` (or `web`, `ai-service`, `mysql`) |
| AI spending today | `prod exec ai-service python -m app.spend` |
| Switch the agent off | `MEALMIND_AGENT_ENABLED=false` in `.env.prod`, then `prod up -d` |
| Backup | `bash deploy/backup.sh` writes to `backups/` and keeps the newest 14 |
| Restore | `bash deploy/restore.sh backups/FILE`. It asks first; everything stored later is lost |
| Free disk space | `docker image prune` and `docker builder prune` |

A backup every night at 02:00 UTC: `crontab -e`, then this line:

```
0 2 * * * cd /home/ubuntu/MealMind && bash deploy/backup.sh >> backups/backup.log 2>&1
```

A backup on the same server does not survive the loss of the server. Copy one to your computer now and then:

```powershell
scp -i $HOME\Downloads\mealmind.pem "ubuntu@mealmind-app.duckdns.org:MealMind/backups/*.sql.gz" .
```

The files contain emails, password hashes and messages. `backups/` is git-ignored. The paused questions and the spending of the day are not in the backup; nothing important is lost with them.

**Never run `prod down -v`:** it deletes the database and the certificates.

## 7. When something goes wrong

| What you see | Likely cause |
|---|---|
| ssh: "Connection timed out" | Your own address changed (other Wi-Fi). Edit the SSH rule of the security group and choose *My IP* again |
| The browser cannot connect at all | Ports 80 and 443 are not open in the security group, or the name leads to another address (`nslookup`) |
| A certificate error | `prod logs web`. Caddy needs port 80 or 443 from everywhere and a name that already leads to the server. It tries again by itself |
| 502 | The backend is not up: `prod ps`, then `prod logs backend` |
| "Access denied for user 'mealmind'" in the backend log | `.env.prod` was made again while the old database still exists. Its passwords are fixed at the first start; put the old file back |
| "run deploy/init-env.sh first" | `.env.prod` or `--env-file .env.prod` is missing |
| A container restarts again and again, `OOMKilled` in `docker inspect` | Not enough memory. Check the swap with `free -h`, or use a larger instance |
| "The AI agent was unavailable" in the chat | The key is missing or wrong: `prod logs ai-service`. The rules keep answering |

## 8. Known limitations

- One server: when it is down, the site is down. An update also interrupts it for a moment.
- No monitoring or alarm. The smoke test runs only when somebody starts it.
- Rate limits are in memory and start again after a restart.
- Emails are not verified, so anybody can register. The daily budgets are what limits the damage.
