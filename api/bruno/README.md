# Family Tree Management API: Bruno collection

Requests for every area of this API: authentication, users, people,
relationships, lineages, events and locations. [Bruno](https://www.usebruno.com)
stores each request as a plain-text `.bru` file, so changes are reviewed like code.

## Open it

1. Create your local environment file (git-ignored) and put your own values in it:

   ```bash
   cp api/bruno/environments/local.example.bru api/bruno/environments/local.bru
   ```

2. In Bruno, choose **Open Collection** and select the `api/bruno` folder.
3. Select the **local** environment in the top-right corner.
4. Start the API with `make up` and `make run`, then work through the
   `Authentication` folder in order. **3. Admin Login** saves the token and tenant
   ID that the other requests use.

## Secrets

This repository is public. Never type a real password or token into a request or
`collection.bru`; put it in `environments/local.bru` and reference it, for example
`{{admin_password}}`. Only `*.example.bru` environment files are committed.
