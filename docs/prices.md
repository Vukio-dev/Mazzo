# Prices

Every day, `.github/workflows/prices.yml` reads Cardmarket's public price guide and stores one price per Card in Supabase. A Card costs the `trend` of its cheapest product in the expansions listed in `catalogue/english-expansions.json`. If something fails, the last prices stay, for 30 days at most.

The same workflow then publishes `values.json` beside the Catalogue, which is what the app uses to say what a Collection is worth: the Value of each Printing that has its own, and the cheapest one of each Card. A Value is the `avg30` of a product. `catalogue/values.py` explains how it finds the Printing of each product. If this part fails, the prices are stored all the same and the last file stays. The app ignores a file older than 30 days.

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
7. In the same run, the step **Work out what each Printing sells for** lists the groups left to check. Follow the next section when there are new ones.

## Check the expensive alternate arts

Cardmarket's list does not say which alternate art a product is, so the job goes by order. That can swap two of them, which matters when one costs a lot. A group with three or more versions of a Card in a product, and one above €50, therefore counts as the cheapest version of its Card until a person has checked it. Leaving one unchecked only makes the figure too low.

The job writes each group like this, in the order of Cardmarket's products and with the `trend` of each one:

```
["OP05-074_r1", "OP05-074_r2", "OP05-074_p5"]  €0.39, €13.62, €939.09  PREMIUM BOOSTER -ONE PIECE CARD THE BEST- [PRB-01]
```

1. Open the Card on Limitless, such as <https://onepiece.limitlesstcg.com/cards/OP05-074>. It has a picture and Cardmarket's price for each version. Its prices are the `trend` of the same day, so use a list from today.
2. For each price in the group, find the version with that price on Limitless and look at its picture.
3. Find the same picture among Bandai's, which are at `https://en.onepiece-cardgame.com/images/cardlist/card/OP05-074_p5.png`, with the id of each Printing. **Go by the picture, never by the id**: Limitless numbers its versions in another way.
4. Add the list to `catalogue/checked-printings.json`. If all the pictures match, paste it as it is. If not, put the ids in the order of the prices: the first id is the Printing of the first price, and so on. If the pictures are too alike to tell, leave the group out.
5. Commit the file and push it. The next run uses it.

The file is a list of those lists, and it can also correct a group that the job does not ask to check. Each list has every Printing of its Card in that product. If Cardmarket or Bandai adds one later, the list no longer fits: the job says so, and the group needs a new check. The file never has Cardmarket's product ids, because their list is not ours to publish.
