# Setup using only a web browser

You need free accounts on Cloudflare, GitHub and Brevo.

## 1. Create the database
1. Cloudflare dashboard > Storage & databases > D1 SQL database > Create Database.
2. Name it `mastain` and create it.
3. Copy the **Database ID** shown on its page.
4. Open its **Console** tab, paste everything from `schema.sql`, and run it. Do this only once.
5. Check: run `SELECT * FROM settings;` and you should see 3 rows.

## 2. Put the server files on GitHub
1. Create a new **private** repository, for example `mastain-server`.
2. Unzip this file and upload its contents, keeping the `src` and `public` folders.
3. Edit `wrangler.toml` and replace `PASTE_YOUR_DATABASE_ID` with your Database ID. Commit.

## 3. Deploy
1. Cloudflare > Workers & Pages > Create application > Import a repository (Connect to Git).
2. Choose your repository. The project name must be `mastain-survey`.
3. Leave the build command empty. Deploy command: `npx wrangler deploy`
4. Deploy, then copy the address ending in `.workers.dev`.

## 4. Add three secrets
Open the Worker > Settings > Variables and Secrets > Add. Choose type **Secret**, then deploy.

| Name | Value |
|---|---|
| SETUP_KEY | a long password that you make up |
| BREVO_KEY | API key from Brevo (SMTP & API section) |
| MAIL_FROM | your sender email, verified in Brevo |

## 5. Create the first admin
1. Open `https://YOUR-ADDRESS/setup.html`
2. Enter the SETUP_KEY and your admin details. This works only once.
3. Open `https://YOUR-ADDRESS`, sign in, and add your salesmen.

Enter the same address as **Server address** in the Android app.

## If something fails
- `Server error`: check the Database ID and that `schema.sql` ran. See the Worker's Logs.
- `Not allowed` on setup: the SETUP_KEY is wrong, or an admin already exists.
- No reset email: check BREVO_KEY, MAIL_FROM and your spam folder.
