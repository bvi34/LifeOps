# Prep

Prep is the suite's morning check: **what should everyone wear today?** It opens on one screen — the
day's weather in a line, then a card per household member with the outer layer in large type
(T-shirt, long sleeves, sweater, light jacket, jacket, winter coat, heavy coat), the bottoms beside
it, the extras as chips, and a small line saying why.

Around the outfit it now carries the rest of a morning:

- **Weather alerts** — active NWS warnings for the day, worst first, as banners above everything.
  A cold-type alert (wind chill, winter storm, freeze…) dresses everybody one step (5°) warmer.
- **UV and pollen** on the day line, and in what people carry (below).
- **Today's plans** — each person's LifeOps calendar blocks and the tasks due that day that
  involve them. Event titles bring gear ("Soccer" → cleats, shin guards, water bottle; "Swim
  lesson" → swimsuit, towel, goggles; "Library day" → library books), an outdoor event on a cold
  day adds a warm layer, and an evening event **stretches that person's window** so the coat
  matches the 8 PM walk home rather than noon.
- **Health** — an open illness shows on the card ("Unwell since Tue: stomach bug — check before
  they head out"); medicines with set reminder times inside the person's day go on the list with
  their dose time; an anaphylaxis allergy adds the auto-injector; asthma adds the inhaler (with why:
  pollen, cold air); a pollen allergy plus moderate-or-higher pollen of that plant adds allergy
  medicine.
- **One checklist per person** — Wear, Bring, For today's plans, Health, Bag — tickable, ticks kept
  for the day. The household adds its own lines: just for this day ("bake sale money") or on chosen
  weekdays ("gym bag", Tue/Thu).
- **Night before** — on Tomorrow the same list is the "lay it out tonight" list. Two optional
  notifications (settings, gear icon): an **evening** summary of tomorrow, one line per person, at
  the hour you pick; and a **morning** check that re-plans from a fresh forecast and speaks up only
  if what somebody should wear or carry changed overnight ("Mia: + rain boots").
- **Schedules** (Schedules tab) — each person's ordinary week: "School, weekdays, leave 7:30,
  back 3:15, lunch provided". On a day it applies, the person is dressed for *their* hours (still
  stretched by any later event) rather than the household's 7 AM–7 PM.
- **Days off** — winter break, a teacher workday, for everyone or one person. A LifeOps calendar
  entry on the day titled like "No school", "Snow day", "Teacher workday", "Winter break" or "Day
  off" counts too: the person's own, or an untagged one-off entry for the whole household. On a day
  off the schedule is set aside, the card says "Home day — Snow day", and recurring bag items are
  hidden (one-offs for that day stay).
- **Daylight** — sunrise and sunset are worked out on the phone (NOAA's solar equations, no
  network) for the forecast's location. If somebody leaves before sunrise or gets back after
  sunset, the card says so and the list gains a light for the stroller, a bright or reflective
  jacket for a child, or reflective gear or a light for everybody else.
- **When the rain starts** — rather than "60% today": rain likely at leave and back, wet on the way
  out but drier by pickup, dry for drop-off but "rain likely by 3:15 PM — pack the rain gear", or
  rain only in the middle of the day. Uses the schedule's times, or the day's timed events.
- **Packed lunch** — a person whose schedule covers 12:30 and does not provide lunch gets a Food
  line: "Packed lunch: Turkey wrap" when one is planned for them, else "Packed lunch — not planned
  yet".

## Meals

The Meals tab is a week of **LifeOps' weekly menu**, the same rows LifeOps and Logistics plan into —
Prep does not keep a second meal plan. What the menu does not know is who a meal is for, so Prep
keeps that one fact beside each row (`files/prep/meals.json`): a row with no entry is a **family**
meal; a row with people on it is an **individual** meal for them.

- **Family meals** are for whoever is home. Breakfast is everybody. Lunch, snack and dinner leave
  out people whose schedule has them out at half past the hour (12:30, 3:30, 6:30) or who have a
  timed calendar event then; the meal says "Mia away (Soccer) — save a plate".
- **Servings** follow age: under 1 eats their own food (0), toddlers ⅓, children under 9 ½, under
  13 ¾, teens 1¼, adults 1, 65+ 0.85 — summed and rounded up to the quarter. Two adults, an
  8-year-old and a toddler come to 3, not 4. Adding a meal suggests this; a planned meal whose
  servings are half a serving or more off says "about 3 for who's eating".
- **Food allergies** from Health (kind *Food*) are checked against the meal's name and its
  recipe's ingredients for the people eating it: "Mia — peanuts (Anaphylaxis): Peanut butter".
  Plain word matching, so it errs towards warning.
- **Packed lunches** — each day lists who needs one; "Plan" adds an individual lunch for them.
- **Prep tonight** — for tomorrow: the lunches to pack, and the ingredients to move from the
  freezer (pantry rows in Logistics whose category, name or note says frozen/freezer).
- **This week needs** — every recipe's ingredients scaled to the servings planned, added up by
  name and unit, marked Need or Have against the Logistics pantry; one button puts the missing
  ones on Logistics' grocery list (its own de-duplicating "add missing" for each recipe).

## Tonight

On the Tomorrow view the first card is **Tonight**, a tickable checklist of what can be done before
bed so the morning is only getting dressed and out:

- **Lay out each person's clothes**, with the outfit and its extras as the note.
- **Pack each person's bag**: their gear for the day's plans, health items (inhaler, auto-injector,
  allergy medicine), anything else to bring, and the household's own bag items.
- **Pack each person's lunch**, named when an individual lunch is planned, else "Nothing planned
  yet".
- **Set out medicine** that is due while they are out.
- **Rain gear by the door** when it is wet as somebody leaves.
- **Move X to the fridge to thaw**, for frozen pantry ingredients of tomorrow's meals.
- The household's **own nightly jobs** ("sign the reading log"), just for tonight or on chosen
  weekdays. The weekday is the day being prepared for, so "Mon" means Sunday night.

Ticks are kept against tomorrow's date, and the Meals tab's "Prep tonight" card ticks the same
lunch and thaw lines. The evening notification ("Tonight: 6 things for tomorrow") lists this
checklist.

## Where the answer comes from

Prep owns almost nothing. It reads two other apps, live and in-process:

- **People** — who to dress. Everyone ticked as a **household member**, youngest first, with their
  age taken from the birth date in People. Nobody ticked → an empty state that opens People.
  No birth date → dressed as an adult, and the card says so.
- **LifeOps' weather** — the cached NWS forecast for the first tracked place, which is the phone's
  own location whenever the home screen's weather tile has found it. Prep never locates the phone
  itself; it tops the forecast up when it is more than 45 minutes old (the tile's own threshold), and
  the refresh button forces it.

- **LifeOps' calendar and tasks** — busy blocks the person owns or is tagged on, and pending tasks
  due that day that involve them. LifeOps' **sun sensitivity: high** lowers their sunscreen UV.
- **Health** — the open episode, active medicines with *At set times* reminders, allergies and
  current conditions.

Each person's LifeOps and Health rows are found by the `personKey` the sync seam stamps on all
three apps; somebody with no row in one of them simply contributes nothing from it.

- **UV** comes from **Open-Meteo** (free, no key), layered into LifeOps' own weather refresh:
  NWS has no UV, so `CurrentConditions.uvIndex` had been null forever. Now each hourly period
  carries its hour's UV and each daytime period the day's maximum, and LifeOps' outdoor score and
  people's UV ceilings start working too. A UV failure never fails the refresh.
- **Pollen** comes from **Google's Pollen API** and needs a key (Google Cloud → enable the Pollen
  API → create a key), entered in Prep's settings. It is kept like Finance's bank tokens: a
  device-bound copy (`secure_prep_access`, excluded from the archive) mirrored into the Secrets
  vault so a restore brings it back. Responses are cached in `cache/prep/` for six hours. Without
  a key the day line offers to add one and everything else works.

Prep stores: per-person **Runs cold / Normal / Runs warm** and the notification settings
(`prep_prefs`), and the household's checklist items and the week's ticks (`files/prep/bag.json`).
Both are its backup slice.

## The rules

All of them are pure Kotlin in `prep/.../logic/` and unit-tested on the JVM.

1. **The window.** Only 7 AM–7 PM counts — the hours people are out. For *today*, hours already past
   are dropped; after 7 PM the screen opens on *tomorrow* (prep the night before).
2. **The coldest moment picks the outer layer.** The lowest *feels-like* (wind chill / heat index,
   from LifeOps' `WeatherMath`) in the window, less the person's offset:

   | Who | Dresses as if it were… |
   |---|---|
   | Baby (< 1 yr) | 8° colder |
   | Toddler (1–2) | 5° colder |
   | Child (3–12) | 3° colder |
   | Teen, adult | as it feels |
   | Older adult (65+) | 5° colder |
   | Runs cold / runs warm | a further 5° colder / warmer |

   | Dress-for temperature | Outer layer |
   |---|---|
   | ≥ 72° | T-shirt |
   | 62–71° | Long sleeves |
   | 54–61° | Sweater or hoodie |
   | 45–53° | Light jacket |
   | 33–44° | Jacket |
   | 15–32° | Winter coat |
   | < 15° | Heavy coat, layered |

3. **Extras**, each with a reason on the card:
   - hat & gloves at ≤ 40°, scarf at ≤ 25°, base layer at ≤ 10°;
   - rain ≥ 40%: rain jacket (over light layers), umbrella for teens and up, rain boots for children,
     a stroller rain cover for babies; 25–39% is an umbrella "just in case";
   - snow or a wintry mix: snow boots (not for babies), snow pants for young children when it is
     cold enough to stick, grippy shoes for older adults when it is icy;
   - a swing of 18° or more from morning to afternoon: "dress in layers";
   - babies and toddlers in a winter coat: **no puffy coat in the car seat** (it compresses and
     leaves the harness loose — coat off, blanket over the buckled straps); babies get a blanket
     whenever it is cool;
   - UV 3+ (2+ for people LifeOps marks as burning easily): sunscreen, plus a sun hat for children
     and the sun-sensitive; UV 6+ adds a sun hat and sunglasses for everyone — but **never
     sunscreen under six months**: shade and a sun hat instead. With no UV reading, "sunny and
     75°+" stands in. Feels-like 88°+, or a heat alert, adds a water bottle.
4. **Shorts** only when the dress-for temperature is ≥ 70°, or ≥ 62° with an afternoon of 78°+;
   never for babies.

When the hourly forecast does not reach the chosen day, the daily one stands in: the night before as
the morning's low, the daytime period as the afternoon's high.

## Wiring

`:prep` depends on `:people`, `:lifeops`, `:health`, `:logistics`, `:vaultkit`, `:securestore`,
`:suiteui` and `:backupkit`; nothing depends on it. The plan is made by one pure function (`PrepPlanner`) from
inputs gathered by `PrepSources`, and both the screen and the notification worker call them, so
they never disagree. It is
`AppId.PREP` with the coat-hanger mark (`hanger`) and an orange accent, installed by
`SandboxApplication`, opened from the home grid, and backed up by `PrepBackupContributor` (preferences, plus `files/prep/`: `bag.json`,
`schedule.json`, `meals.json`).
