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
| `GMAIL_USERNAME` | `ayushcoder69@gmail.com` |
| `GMAIL_APP_PASSWORD` | Gmail App Password |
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
