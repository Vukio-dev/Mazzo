# Tournament Decks

`.github/workflows/tournaments.yml` reads the pages of One Piece Top Decks that `catalogue/tournaments.json` names and publishes one public file, `tournaments.json`, beside the Catalogue. It keeps the lists of the last 6 months with a Leader and 50 cards, with their event, placing and date. If something fails, the last file stays and GitHub reports it.

**Never store or print player names or countries**, not even in a test or an issue. The job reads only the columns that `tournaments.json` names.

## Permission

The site has not given it yet. Its `robots.txt` allows reading those pages, but nothing on it allows publishing its lists elsewhere. On 2026-12-30 the maintainer chose to publish them meanwhile, with credit and a link, and to remove them if the site asks: see the end of this page. Its [contact form](https://onepiecetopdecks.com/contact-us/) is the way to ask.

## Running it

On 2026-12-26 the site closed the connection to an automated request, even for `robots.txt`. On 2026-12-30 it answered normally, and the job's reader found 1,795 Decks in the pages that `catalogue/tournaments.json` names. That was from a home connection, so GitHub's may still be refused. If it refuses again, do not work around that.

To start it:

1. Run the **Tournament Decks** workflow by hand. It says how many lists it read from each page.
2. Turn on its `schedule`. The site was told that it would be read at most once a day, so do not also run it by hand on a day when it has run.

`catalogue/tournaments.json` has the address of each page, one per Set and region, the exact heading of the columns with the date, the placing and the event, and how the dates are written. The column with the lists, such as `1nOP18-001a4nOP13-016`, needs no heading, because the site sometimes leaves it out.

## For each new Set

Add its English and Japanese pages to `pages`, and remove those whose lists are all older than 6 months.

## If the source changes or refuses

The app shows the name and the link that travel in the file, so another source only changes the job and `tournaments.json`. To delete the lists at once, upload over `tournaments.json`, in the `catalogue` bucket, a file with the same `source` and `"decks": []`. The app then says that there are no Tournament Decks right now.
