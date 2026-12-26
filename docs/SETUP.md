# Create a CraftShare group
You need free GitHub and Cloudflare accounts, git and Node.js. Friends who join need none of these.

1. On GitHub, make a **private** repository with a README, for your saves.
2. Make a fine-grained token for only that repository, with **Contents: Read and write**.
3. In a terminal:

       git clone https://github.com/craftshare/craftshare.github.io
       cd craftshare.github.io/worker
       npx wrangler login
       npx wrangler d1 create craftshare

4. Put the database ID it prints into `wrangler.toml`.
5. Then run these. For REPO type `yourname/yourrepo`.

       npx wrangler deploy
       npx wrangler secret put REPO
       npx wrangler secret put GITHUB_TOKEN
       curl -s https://api.minecraftservices.com/publickeys | npx wrangler secret put MOJANG_KEYS

6. Copy the `https://....workers.dev` link that deploy printed. In the game: CraftShare > Settings > paste > **Join group**.
7. Send that link to friends you trust, then add their usernames in Settings. Anyone with the link and a Minecraft account can create up to 3 servers in your repository.
