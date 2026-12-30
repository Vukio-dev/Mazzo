# Tournament Decks

`.github/workflows/tournaments.yml` reads the newest pages of Tournament Decks of One Piece Top Decks and publishes one public file, `tournaments.json`, beside the Catalogue. It keeps the lists of the last 6 months with a Leader and 50 cards, with their event, placing and date. If something fails, the last file stays and GitHub reports it.

**Never store or print player names or countries**, not even in a test or an issue. The job reads only the columns that `tournaments.json` names.

## Permission

The site has not given it yet. Its `robots.txt` allows reading those pages, but nothing on it allows publishing its lists elsewhere. On 2026-12-30 the maintainer chose to publish them meanwhile, with credit and a link, and to remove them if the site asks: see the end of this page. Its [contact form](https://onepiecetopdecks.com/contact-us/) is the way to ask.

## Running it

It runs once a day since 2026-12-30, when a first run by hand published 1,795 Decks. The site was told that it would be read at most once a day, so do not also run it by hand on a day when it has run.

On 2026-12-26 the site closed the connection to an automated request, even for `robots.txt`. If it refuses again, do not work around that.

`catalogue/tournaments.json` has the address of the index of the source (`link`), how the addresses of the pages of each region start (`pages`), the exact heading of the columns with the date, the placing and the event, and how the dates are written. The column with the lists, such as `1nOP18-001a4nOP13-016`, needs no heading, because the site sometimes leaves it out.

## New Sets

They are found by themselves. Each run reads the index and then the first 4 pages of each region that it links, which are the newest. It skips a page without lists, such as that of a Set that has just come out. The job fails, and the last file stays, if:

- the index or a page cannot be downloaded;
- the index links fewer than 4 pages of a region;
- a page has lists but none can be read;
- no list is from the last 30 days, because then the index probably no longer gives the newest pages.

## If the source changes or refuses

The app shows the name and the link that travel in the file, so another source only changes the job and `tournaments.json`. To delete the lists at once, upload over `tournaments.json`, in the `catalogue` bucket, a file with the same `source` and `"decks": []`. The app then says that there are no Tournament Decks right now.
