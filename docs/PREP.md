# Prep

Prep is the suite's morning check: **what should everyone wear today?** It opens on one screen — the
day's weather in a line, then a card per household member with the outer layer in large type
(T-shirt, long sleeves, sweater, light jacket, jacket, winter coat, heavy coat), the bottoms beside
it, the extras as chips, and a small line saying why.

## Where the answer comes from

Prep owns almost nothing. It reads two other apps, live and in-process:

- **People** — who to dress. Everyone ticked as a **household member**, youngest first, with their
  age taken from the birth date in People. Nobody ticked → an empty state that opens People.
  No birth date → dressed as an adult, and the card says so.
- **LifeOps' weather** — the cached NWS forecast for the first tracked place, which is the phone's
  own location whenever the home screen's weather tile has found it. Prep never locates the phone
  itself; it tops the forecast up when it is more than 45 minutes old (the tile's own threshold), and
  the refresh button forces it.

The one thing Prep stores is per person: **Runs cold / Normal / Runs warm** (`prep_prefs`), which is
the whole of its backup slice.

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
   - sunny and 75°+: sunscreen, plus a sun hat for children — but **never sunscreen under six
     months**: shade and a sun hat instead; feels-like 88°+ adds a water bottle.
4. **Shorts** only when the dress-for temperature is ≥ 70°, or ≥ 62° with an afternoon of 78°+;
   never for babies.

When the hourly forecast does not reach the chosen day, the daily one stands in: the night before as
the morning's low, the daytime period as the afternoon's high.

## Wiring

`:prep` depends on `:people`, `:lifeops`, `:suiteui` and `:backupkit`; nothing depends on it. It is
`AppId.PREP` with the coat-hanger mark (`hanger`) and an orange accent, installed by
`SandboxApplication`, opened from the home grid, and backed up by `PrepBackupContributor`.
