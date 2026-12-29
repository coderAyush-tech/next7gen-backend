# Deploying Next7Gen Backend to Render with Docker

## 1. Push the backend repository

Create a GitHub repository for this backend folder and push the `main` branch. Do not add `.env` to Git; it contains passwords and is ignored already.

## 2. Create the Render service

1. In Render, choose **New** > **Web Service**.
2. Select the GitHub backend repository, not the `NEXTS7GEN` frontend repository.
3. Render detects the included `Dockerfile`. Choose the **Free** instance type if suitable.
4. Set the region to Singapore for lower latency in India.
5. Add the environment variables below, then deploy.

## 3. Render environment variables

| Key | Value |
| --- | --- |
| `MONGODB_URI` | Public MongoDB Atlas connection string. Localhost will not work on Render. |
| `MAIL_SCRIPT_URL` | Google Apps Script deployment URL ending in /exec |
| `MAIL_SCRIPT_SECRET` | Same random secret as the Google script property |
| `ADMIN_EMAIL` | `ayushcoder69@gmail.com` |
| `JWT_SECRET` | Long random secret |
| `ADMIN_MASTER_USERNAME` | `admin` |
| `ADMIN_MASTER_PASSWORD` | Strong admin password |
| `CORS_ALLOWED_ORIGINS` | `https://nexts7ge.netlify.app` |

## 4. Connect the frontend

After Render gives a public URL, add `/api` and set it in Netlify:

```text
VITE_API_BASE_URL=https://YOUR-RENDER-SERVICE.onrender.com/api
```

Trigger a new Netlify deployment after saving the variable.

## Important

`mongodb://localhost:27017/next7gen` works only on your own computer. A Render service needs MongoDB Atlas or another publicly reachable MongoDB database.

## Gmail notifications on Render Free

1. Create a standalone project at https://script.google.com and paste the contents of AdmissionMail.gs into Code.gs.
2. Generate a random secret of at least 32 characters. In Project Settings, add it under Script Properties as MAIL_SCRIPT_SECRET. Keep it out of Git, URLs and frontend variables.
3. Choose Deploy > New deployment > Web app. Execute as yourself and allow Anyone, including anonymous callers. Review and authorize the mail permission. The script checks the secret before sending any message.
4. Copy the deployed /exec URL into MAIL_SCRIPT_URL and set MAIL_SCRIPT_SECRET to the matching value in the backend environment. Set ADMIN_EMAIL to the institute inbox. For local testing use an isolated database and test addresses you control.
5. Test an admission and verify both inboxes and the quoted fee. HTTP 202 means the admission was saved but at least one send was unconfirmed. Check Apps Script executions and Gmail quota before retrying any mail. Do not resubmit the admission.

If MAIL_SCRIPT_URL is empty, SMTP uses GMAIL_USERNAME and GMAIL_APP_PASSWORD on networks that allow outbound port 587. Render Free blocks this port.
