# Jeltia Backend — Deployment Guide

## Prerequisites on your Debian 13 VM

```bash
# Install Rust (as your regular user, not root)
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
source "$HOME/.cargo/env"

# Install system packages
sudo apt update
sudo apt install -y nginx certbot python3-certbot-nginx build-essential pkg-config
```

---

## 1 — Configure secrets

```bash
cp .env.example .env
nano .env   # Fill in every value marked with PUT_YOUR_...
```

Values you must fill in:

| Variable | Where to find it |
|---|---|
| `WATSONX_API_KEY` | IBM Cloud → Manage → Access (IAM) → API keys → Create |
| `WATSONX_PROJECT_ID` | watsonx.ai → your project → Manage tab → General → Project ID |
| `WATSONX_REGION` | The region of your watsonx.ai instance (e.g. `us-south`) |
| `APP_SECRET_KEY` | Run: `openssl rand -hex 32` and paste the output |

---

## 2 — Build the release binary

```bash
cargo build --release
# Binary is at: target/release/jeltia-backend
```

---

## 3 — Deploy to the VM

```bash
# Create the deployment directory and service user
sudo mkdir -p /opt/jeltia
sudo useradd --system --no-create-home --shell /usr/sbin/nologin jeltia

# Copy the binary and secrets
sudo cp target/release/jeltia-backend /opt/jeltia/
sudo cp .env /opt/jeltia/.env

# Lock down the .env file — only root and the jeltia user can read it
sudo chown root:jeltia /opt/jeltia/.env
sudo chmod 640 /opt/jeltia/.env

# Lock down the binary
sudo chown root:jeltia /opt/jeltia/jeltia-backend
sudo chmod 750 /opt/jeltia/jeltia-backend
```

---

## 4 — Install and start the systemd service

```bash
sudo cp systemd/jeltia-backend.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable jeltia-backend
sudo systemctl start jeltia-backend

# Verify it is running
sudo systemctl status jeltia-backend
```

---

## 5 — Configure Nginx

```bash
# Replace api.yourdomain.com in the config with your actual domain
sudo cp nginx/jeltia.conf /etc/nginx/sites-available/jeltia
sudo nano /etc/nginx/sites-available/jeltia   # update server_name

sudo ln -s /etc/nginx/sites-available/jeltia /etc/nginx/sites-enabled/jeltia
sudo nginx -t
sudo systemctl reload nginx
```

---

## 6 — Get a free TLS certificate (Let's Encrypt)

Your domain's DNS must already point to this VM's public IP before running this.

```bash
sudo certbot --nginx -d api.yourdomain.com
```

Certbot automatically fills in the certificate paths in your Nginx config and sets up auto-renewal via a systemd timer.

---

## 7 — Verify the full stack

```bash
# Health check (should return {"status":"ok"})
curl https://api.yourdomain.com/health

# Test PDF analysis (replace values as needed)
curl -X POST https://api.yourdomain.com/analyze-pdf \
  -H "X-App-Token: YOUR_APP_SECRET_KEY" \
  -F "pdf=@/path/to/test.pdf"
```

---

## Updating the backend

```bash
cargo build --release
sudo systemctl stop jeltia-backend
sudo cp target/release/jeltia-backend /opt/jeltia/
sudo systemctl start jeltia-backend
```

---

## Viewing logs

```bash
# Live log stream
sudo journalctl -u jeltia-backend -f

# Last 100 lines
sudo journalctl -u jeltia-backend -n 100
```

---

## Firewall (ufw)

```bash
sudo apt install -y ufw
sudo ufw allow OpenSSH
sudo ufw allow 'Nginx Full'   # ports 80 and 443
sudo ufw enable
```
Port 3000 is **not** opened — it only listens on `127.0.0.1` and is never reachable from outside.
