# ShareBite — Free Go-Live Guide

This guide walks you through deploying ShareBite with **$0/month** tiers (suitable for demos and small pilots). All core features work: donations, NGO accept, volunteer GPS, SMS needy intake, compost, QR camera scan, and ML freshness.

---

## What you need (free stack)

| Piece | Free service | Role |
|--------|----------------|------|
| **MySQL database** | [Neon](https://neon.tech) or [PlanetScale](https://planetscale.com) | Cloud MySQL (replace local XAMPP) |
| **Backend API** | [Render](https://render.com) or [Railway](https://railway.app) | Spring Boot JAR |
| **Frontend** | [Vercel](https://vercel.com) or [Netlify](https://netlify.com) | React static build |
| **SMS** | [Twilio trial](https://twilio.com) | Needy `FOOD` / `HELP` / `HUNGRY` texts |
| **ML freshness** | Your `ML_VISION_API_KEY` (Google API key) | Food photo screening |
| **File uploads** | Render/Railway disk (ephemeral) or Cloudinary free tier | Donation photos |

Optional: Python CNN service on Render (second free web service) if `freshness.mode=PYTHON` or `HYBRID`.

---

## Step 1 — Cloud database (Neon recommended)

1. Sign up at https://neon.tech (free tier, no credit card on many regions).
2. Create a project → **PostgreSQL** is default; for ShareBite you need **MySQL**.
   - Alternative: **PlanetScale** (MySQL-compatible, free tier) or **Aiven** free MySQL trial.
3. If using **Neon MySQL** (when available) or **PlanetScale**:
   - Copy connection string: host, port, database, user, password.
4. Update backend env (do not commit secrets):

```properties
spring.datasource.url=jdbc:mysql://YOUR_HOST:3306/bitesharing?useSSL=true&serverTimezone=UTC
spring.datasource.username=YOUR_USER
spring.datasource.password=YOUR_PASSWORD
spring.jpa.hibernate.ddl-auto=update
```

5. First deploy will auto-create tables (`ddl-auto=update`).

**Tip:** Export local DB once if you have test data:
```bash
mysqldump -u root -p bitesharing > bitesharing_backup.sql
mysql -h YOUR_HOST -u USER -p bitesharing < bitesharing_backup.sql
```

---

## Step 2 — Deploy backend (Render free web service)

1. Push code to **GitHub**.
2. Render → **New → Web Service** → connect repo.
3. Settings:
   - **Root directory:** `sharebite_may-master/backend` (adjust if nested)
   - **Build:** `./mvnw -DskipTests package` or `mvn -DskipTests package`
   - **Start:** `java -jar target/*.jar`
   - **Instance:** Free
4. **Environment variables** (Render dashboard):

```
SPRING_PROFILES_ACTIVE=prod
JWT_SECRET=long-random-string-min-32-chars
ML_VISION_API_KEY=your_google_api_key
TWILIO_ACCOUNT_SID=...
TWILIO_AUTH_TOKEN=...
TWILIO_PHONE_NUMBER=+1...
TWILIO_VALIDATE_SIGNATURE=false
spring.datasource.url=jdbc:mysql://...
spring.datasource.username=...
spring.datasource.password=...
freshness.mode=ML_VISION
```

5. Note your URL: `https://sharebite-api.onrender.com`

6. **WebSocket:** Render supports WebSockets on the same URL (`/ws`).

7. **CORS:** In `SecurityConfig.java`, add your Vercel URL to allowed origins before deploy.

---

## Step 3 — Deploy frontend (Vercel free)

1. Vercel → Import GitHub repo.
2. **Root directory:** `sharebite_may-master/frontend`
3. **Build:** `npm run build`
4. **Output:** `build`
5. Environment variables:

```
REACT_APP_API_URL=https://sharebite-api.onrender.com/api
REACT_APP_WS_URL=https://sharebite-api.onrender.com/ws
REACT_APP_SMS_HELPLINE=+1234567890
```

6. Deploy → you get `https://your-app.vercel.app`

---

## Step 4 — Twilio SMS (needy requests)

1. Twilio console → buy/get a phone number.
2. **Messaging →** phone number → **Webhook URL:**
   ```
   https://sharebite-api.onrender.com/api/sms/webhook
   ```
   Method: **POST**
3. Set `TWILIO_PHONE_NUMBER` on backend (shown in Needy panel via `/api/public/config`).
4. Test: text **FOOD** to your Twilio number from a phone.

For local testing, use **ngrok**:
```bash
ngrok http 8080
```
Point Twilio webhook to `https://xxxx.ngrok.io/api/sms/webhook`.

---

## Step 5 — End-to-end test checklist (production)

Run through once after deploy:

| # | Role | Action | Expected |
|---|------|--------|----------|
| 1 | Admin | Approve registered users | Status APPROVED |
| 2 | Hotel | Publish donation + photo + address | AVAILABLE |
| 3 | Needy | Request meal OR SMS FOOD | PENDING request |
| 4 | NGO | Accept request / request donation | ACCEPTED |
| 5 | Volunteer | Claim from **Available pickups** | ASSIGNED |
| 6 | Volunteer | **Track** → allow GPS | Map + bike moving |
| 7 | Volunteer | **Scan Pickup QR** | PICKED_UP |
| 8 | Volunteer | **Scan Delivery QR** | delivery verified |
| 9 | Volunteer | Upload proof → **Delivered** | DELIVERED |
| 10 | Needy | **Live map** while volunteer en route | Real-time bike |
| 11 | Compost | Schedule + upload compost proof | COMPOSTED |
| 12 | Hotel | View **Fingerprint** on delivered request | SHA-256 hash |

---

## Step 6 — HTTPS and camera QR

- Camera QR requires **HTTPS** (Vercel provides this).
- Use **Chrome or Edge** on phone for best camera support; Safari uses jsQR fallback.

---

## Free tier limits (know before demo)

| Service | Limit |
|---------|--------|
| Render free | Sleeps after 15 min idle; cold start ~30s |
| Neon / PlanetScale | Storage & connection caps |
| Twilio trial | Credit only; verify recipient numbers in trial |
| Vercel | 100GB bandwidth/month (plenty for demos) |

---

## Optional upgrades (still low cost)

- **Cloudinary** free: persistent image uploads (Render disk resets on redeploy).
- **UptimeRobot** free: ping API every 5 min to reduce Render sleep.
- **Custom domain** on Vercel: free SSL.

---

## Quick local dev (unchanged)

```bash
# MySQL local, then:
cd backend && mvn spring-boot:run
cd frontend && npm start
```

Set `ML_VISION_API_KEY` or `GEMINI_API_KEY` in env or `application.properties`.

---

## Support contacts in app

- **ShareBite** gradient branding appears on all panels and stat cards.
- SMS helpline loads from `TWILIO_PHONE_NUMBER` via `GET /api/public/config`.

---

**Team Alpha — ShareBite**  
*Fighting Hunger, One Meal at a Time.*
