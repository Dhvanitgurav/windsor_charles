# ShareBite — Feature Testing Checklist

Use this after starting **MySQL**, **backend** (`mvn spring-boot:run`), and **frontend** (`npm start`).

## Accounts needed
Register and **Admin-approve** one user per role: HOTEL, NGO, VOLUNTEER, NEEDY, COMPOST_AGENCY.

---

## 1. Donation → NGO → Volunteer

| Step | Who | Action | Pass? |
|------|-----|--------|-------|
| 1 | Hotel | Publish donation (photo + address, no lat/long required) | ☐ |
| 2 | NGO | Accept needy request OR tap **Request** on donation | ☐ |
| 3 | Volunteer | See item under **Available pickups** (status ACCEPTED) | ☐ |
| 4 | Volunteer | **Accept** claim | ☐ |
| 5 | Volunteer | **Track** — allow location | ☐ |
| 6 | Volunteer | **Scan Pickup QR** (hotel shows QR on request) | ☐ |
| 7 | Volunteer | **Scan Delivery QR** at recipient | ☐ |
| 8 | Volunteer | Upload proof → **Delivered** | ☐ |

## 2. Voice food request (homepage, no login)

| Step | Action | Pass? |
|------|--------|-------|
| 1 | Open `/` logged out — **Need Food Help?** card below hero | ☐ |
| 2 | Choose मराठी / हिंदी / English, tap **Speak & Request Food** | ☐ |
| 3 | Allow microphone + location when prompted | ☐ |
| 4 | Say e.g. `खाना चाहिए`, `जेवण पाहिजे`, or `I need food` | ☐ |
| 5 | Success message; NGO sees pending row with voice text / phone | ☐ |
| 6 | `POST /api/voice-request` works without JWT (check network tab) | ☐ |
| 7 | Deny GPS — request still submits with warning | ☐ |
| 8 | Deny mic — retry message shown | ☐ |
| 9 | Admin hunger heatmap includes voice/SMS GPS when present | ☐ |

## 2b. Admin Live Tracking + Food Rescue Radar

| Step | Who | Action | Pass? |
|------|-----|--------|-------|
| 1 | Admin | Open **Live Tracking** tab — fleet map shows real volunteers (not placeholder cities) | ☐ |
| 2 | Volunteer | Accept delivery + start **Track** (GPS or address) | ☐ |
| 3 | Admin | Map marker moves; table shows volunteer name + last ping | ☐ |
| 4 | Hotel | Publish donation expiring within ~2 hours | ☐ |
| 5 | Admin | **Food Rescue Radar** card appears with countdown | ☐ |
| 6 | Admin | **Blast rescue alert** — volunteer sees snackbar + refreshed pickups | ☐ |

## 3. Needy + SMS

| Step | Action | Pass? |
|------|--------|-------|
| 1 | Needy panel shows SMS number from config | ☐ |
| 2 | Text `FOOD` to Twilio number (webhook → `/api/sms/webhook`) | ☐ |
| 3 | NGO sees new **pending** request | ☐ |
| 4 | After volunteer assigned, needy gets SMS (if phone on request) | ☐ |
| 5 | Needy **Live map** shows bike while ASSIGNED/PICKED_UP | ☐ |

## 4. Compost

| Step | Action | Pass? |
|------|--------|-------|
| 1 | Compost agency sees COMPOST donations | ☐ |
| 2 | Schedule pickup | ☐ |
| 3 | Upload proof → COMPOSTED — hidden from active list | ☐ |

## 5. Camera QR

| Step | Action | Pass? |
|------|--------|-------|
| 1 | Volunteer **Scan Pickup QR** opens camera (HTTPS or localhost) | ☐ |
| 2 | Scan succeeds OR manual token works | ☐ |

## 6. Branding

| Step | Action | Pass? |
|------|--------|-------|
| 1 | Panel header shows green/cyan **ShareBite** + panel title | ☐ |
| 2 | Stat cards show **ShareBite** mark instead of MUI icons | ☐ |

---

See **FREE_GO_LIVE_GUIDE.md** for cloud deployment.
