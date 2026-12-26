# Tournament Decks

`.github/workflows/tournaments.yml` reads the pages of One Piece Top Decks that `catalogue/tournaments.json` names and publishes one public file, `tournaments.json`, beside the Catalogue. It keeps the lists of the last 6 months with a Leader and 50 cards, with their event, placing and date. If something fails, the last file stays and GitHub reports it.

**Never store or print player names or countries**, not even in a test or an issue. The job reads only the columns that `tournaments.json` names.

## Before the first run

The job is off, because the site refused an automated request on 2026-12-26: it closed the connection, even for `robots.txt`. Do not work around that. Settle it with the site first, through its [contact form](https://onepiecetopdecks.com/contact-us/). If the answer is no, the job has to read Limitless instead.

Then:

1. Open one page of the source in a browser and fill in `catalogue/tournaments.json`:
   - `pages`: the address of each page, one per Set and region, for the last 6 months.
   - `columns`: the exact heading of the columns with the list, the date, the placing and the event. The list looks like `1nOP18-001a4nOP13-016`.
   - `dateFormat`: how the dates are written, such as `%m/%d/%Y`. Check it against a day above 12.
2. Commit it, push it and run the **Tournament Decks** workflow by hand. It says how many lists it read from each page.
3. Turn on its `schedule`. The site was told that it would be read at most once a day, so do not also run it by hand on a day when it has run.

## For each new Set

Add its English and Japanese pages to `pages`, and remove those whose lists are all older than 6 months.

## If the source changes or refuses

The app shows the name and the link that travel in the file, so another source only changes the job and `tournaments.json`. To delete the lists at once, upload over `tournaments.json`, in the `catalogue` bucket, a file with the same `source` and `"decks": []`. The app then says that there are no Tournament Decks right now.
