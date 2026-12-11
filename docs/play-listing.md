# Google Play store listing (en-US)

Text for Play Console → **Grow → Store presence → Main store listing**. Copy each block as is;
the limits are Play's, and the counts are checked (see the end of this file).

---

## App name (30 max)

```
WishVault: Price Drop Tracker
```

## Short description (80 max)

```
Save products from any shop and get alerts when prices drop or they're back.
```

## Full description (4,000 max)

```
Want something, but not at today's price? Save it to WishVault and let the app watch it for you. When the price drops, reaches your target, or the item comes back in stock, you get a notification.

ADD FROM ANY SHOPPING APP
• Tap Share → WishVault in Amazon, Flipkart, your browser or any other shopping app.
• The name, picture and price fill in by themselves, even from short links.
• Or paste a link, or type the details yourself.

PRICE DROP ALERTS
• Prices are checked automatically every day, and you can start a check yourself twice a day.
• See the old and new price and how much you save, right on your wishlist.
• Set a target price and get told the moment an item reaches it.
• Know when an item is out of stock, when it is back, and when a product page no longer exists.
• A price history chart for every item shows whether today's price is really a good deal.

ORGANISE YOUR WISHES
• Several wishlists: birthday, home, gadgets, whatever you like.
• Categories, priorities, notes and your own photos.
• Target dates with reminders, so you don't miss the moment you wanted to buy.
• Each item keeps its own currency; totals show every currency (₹, $, €…) side by side.
• Insights: your wishlist total, what you bought this month and year, and where your money goes by category and priority.
• A home-screen widget with your top items and your total.

YOUR DATA, ON ALL YOUR DEVICES
• Sign in with Google and your wishlist syncs across your phones and is backed up to the cloud.
• Works offline: add and edit anything without a connection; it syncs when you're back online.
• Export a backup file or a spreadsheet (CSV) whenever you want.
• Delete your account and all its data from inside the app at any time.

CLEAN AND PRIVATE
• No ads. No tracking or analytics. We never sell your data.
• A clean Material You design with light and dark themes.

WishVault reads the public product pages of the links you save to check their prices. It is an independent app and is not affiliated with Amazon, Flipkart or any other store.
```

---

## Store settings (Play Console → Store settings)

| Field | Value |
| :--- | :--- |
| App type / category | **App** / **Shopping** (Google's examples for Shopping include price comparison) |
| Tags (up to 5) | Chosen from Play's fixed list in Store listing → Tags. Search for: *Shopping*, *Price comparison*, *Deals* / *Coupons*, *Shopping list* / *Wish list*, *Online shopping*, *Productivity*; keep the 5 closest. Only tags that describe the app (no store names) |
| Contact email | the same address as `CONTACT_EMAIL` on Render |
| Website | optional; leave empty for now |
| Privacy policy | `https://wishvault-api.onrender.com/privacy` |

## Release notes for the first test release (500 max)

```
First test release of WishVault:
• Save products from any shopping app with Share → WishVault
• Daily price checks with price-drop, target price and back-in-stock alerts
• Price history, several wishlists, categories, reminders and a home-screen widget
• Sign in with Google to sync across devices; works offline
Thanks for testing! Tell us what breaks or feels confusing.
```

## Graphics checklist

| Asset | Size | Status |
| :--- | :--- | :--- |
| App icon | 512 × 512 PNG, 32-bit, up to 1 MB | ready (you have it) |
| Feature graphic | 1024 × 500 PNG or JPEG, no transparency | to do |
| Phone screenshots | 2 to 8; 16:9 or 9:16, each side 320 to 3,840 px | to do (Home with a price-drop card, item detail with price history, add from share, Insights, widget, Settings) |

---

## Wording rules followed

Play rejects or limits listings that break its metadata policy, so this text avoids:
- superlatives or rankings ("best", "#1", "top"), prices or promotions in the name or short description;
- repeated keywords, emoji or ALL-CAPS words in the name (section headings in the full description are fine);
- implying a link with the stores named: they are named only to say where links come from, with a
  non-affiliation line at the end;
- claims the app can't back up (every feature listed exists in the current build).

Character counts, checked when written: name 29/30, short description 76/80, full description 2,034/4,000, release notes 372/500.
