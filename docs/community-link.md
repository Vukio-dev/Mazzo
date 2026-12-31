# The page of a Community link

The page and its rule are published from `mazzo/site.yaml` in the private `charts` repo, and [`join.html`](join.html) is a copy. Change both together.

`https://mazzo.vukio.dev/join/MC-…` opens Mazzo. Whoever does not have it sees [`join.html`](join.html), one page for every code. It never says the name of the Community, who shared the link or whether the code works, because it never asks the server.

## Page

Serve `join.html` beside the page of `/add/`. If the site lists its files one by one, add it there too.

## Rule of nginx

Beside the one of `/add/`, and then restart nginx:

```nginx
location /join/ {
    access_log off;
    add_header Referrer-Policy no-referrer;
    try_files /join.html =404;
}
```

The proxy in front of nginx may keep its own log, and needs for `/join/` whatever it has for `/add/`. The header stops the browser from sending the address, with its code, in the `Referer` of the next request, such as the one for the icon.

## Android link

`assetlinks.json` is for the whole domain, so it needs nothing for `/join/`. Only if the published one has `dynamic_app_link_components` does it need `/join/*` there. It lists both apps, `dev.vukio.mazzo` and the old `com.vukio.mazzo`, with the same fingerprint, that of the release key. The old one stays while it is in use.

## Check once published

- `curl -i https://mazzo.vukio.dev/join/MC-00000000` answers 200 with the page.
- After opening it in a browser, neither the log of nginx nor that of the proxy has `MC-00000000`.
- The link opens Mazzo on a phone that has it, and the page on one that does not. "Open in Mazzo" works after installing.
