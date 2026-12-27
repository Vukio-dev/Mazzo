# The page of a Community link

> **Draft for the maintainer to publish (#131).** An agent wrote it from the decisions about Friend links (#72) and the research about Android links (#59). The real page and rule of `/add/` are in the private `charts` repo, so nobody has compared them with this. Where they differ, follow those of `/add/`. Remove this notice once published.

`https://mazzo.vukio.dev/join/MC-…` opens Mazzo. Whoever does not have it sees [`join.html`](join.html), one page for every code. It never says the name of the Community, who shared the link or whether the code works, because it never asks the server.

Publish it before the first release that accepts these links.

## Page

Serve `join.html` beside the page of `/add/`. If the site lists its files one by one, add it there too.

## Rule of nginx

Beside the one of `/add/`, and then restart nginx:

```nginx
location /join/ {
    access_log off;
    try_files /join.html =404;
}
```

The proxy in front of nginx may keep its own log, and needs for `/join/` whatever it has for `/add/`. The page also sends no `Referer`, because the browser would otherwise put the code in the log of the next request to the site, such as the one for its icon. Check that the page of `/add/` does the same.

## Android link

`assetlinks.json` is for the whole domain, so it needs no change. Only if the published one has `dynamic_app_link_components` does it need `/join/*` there.

## Check once published

- `curl -i https://mazzo.vukio.dev/join/MC-00000000` answers 200 with the page.
- After opening it in a browser, neither the log of nginx nor that of the proxy has `MC-00000000`.
- The link opens Mazzo on a phone that has it, and the page on one that does not. "Open in Mazzo" works after installing.
