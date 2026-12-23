# Prices

Every day, `.github/workflows/prices.yml` reads Cardmarket's public price guide and stores one price per Card in Supabase. A Card costs the `trend` of its cheapest product in the expansions listed in `catalogue/english-expansions.json`. If something fails, the last prices stay, for 30 days at most.

The price guide only has product ids. Cardmarket's product list says which Card each one is, but downloading it needs a login, so the maintainer uploads it by hand. **Never commit that list**: it is Cardmarket's, and this repo is public.

## The first time

1. Publish the migrations, as `server.md` explains.
2. In the Supabase dashboard, open **Storage** and create a bucket named `cardmarket`. Leave **Public bucket** off.
3. Follow the steps below.

## For each new Set or deck

1. Sign in to Cardmarket, open its [data downloads](https://www.cardmarket.com/en/OnePiece/Data/Product-List) and download the One Piece singles: `products_singles_18.json`. Keep it outside the repo.
2. In the repo, list the ten newest expansions that are not in `english-expansions.json`, with the path of your download at the end:

   ```sh
   jq -r --slurpfile listed catalogue/english-expansions.json '
     [.products | group_by(.idExpansion)[] | min_by(.dateAdded) + {size: length}
       | select($listed[0][.idExpansion | tostring] == null)]
     | sort_by(.dateAdded)[-10:][]
     | "\(.idExpansion)  \(.dateAdded[:10])  \(.size) products  \(.name)  https://www.cardmarket.com/en/OnePiece/Products?idProduct=\(.idProduct)"
   ' ~/Downloads/products_singles_18.json
   ```

3. Open the link of each one to see its name and languages. The same Set usually has two: skip the one marked "Non-English", "Japanese" or "Asia Region Legal". If in doubt, leave it out: no price is better than a wrong one.
4. In the `cardmarket` bucket, delete the old `products_singles_18.json` and upload the new one with that same name. Do it before the next step, because the job fails if a listed expansion has no products.
5. Add the id and name of each English expansion to `catalogue/english-expansions.json`, commit it and push it.
6. Run the **Prices** workflow by hand (`gh workflow run prices.yml`) and check that it says how many Cards have a price.
