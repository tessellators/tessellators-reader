---
title: Hidden settings of other programs
tags: [sample, reader]
---

# The Garden Notebook

A sample file that uses **everything** Reader shows in Markdown. You should see *formatted text* and never the signs behind it, such as stars or hashes.

Jump to [the table](#what-grows-where), to [the code](#a-small-program) or to [the end](#the-end). A link to a website asks first: [example.org](https://example.org). So does a bare address: https://example.org/garden.

## Lists

- Tomatoes need sun
- Herbs
  - Basil likes water
  - Thyme does not
    - Not even in summer
- Beans climb

1. Dig
2. Sow
3. Wait

Things to do:

- [x] Buy seeds
- [x] Mend the fence
- [ ] Water the beans
- [ ] Write it all down

## Quotes and notes

> If you have a garden and a library, you have everything you need.
>
> > A quote inside a quote stands further in.

> [!NOTE]
> A note explains something on the side.

> [!TIP]
> Water in the evening. Less of it is lost to the sun.

> [!WARNING]
> Frost until mid May can kill young plants.

## What grows where

| Plant    | Bed   | Sown     | Harvest in days |
|:---------|:-----:|:---------|----------------:|
| Radish   | North | March    |              28 |
| Lettuce  | North | April    |              55 |
| Tomato   | South | February |             120 |
| Pumpkin  | East  | May      |             110 |

A wider table scrolls sideways:

| Month | Morning | Midday | Evening | Remember |
|---|---|---|---|---|
| June | Water the seedlings | Shade for lettuce | Water the tomatoes | Tie up the beans before they fall over |
| July | Pick beans | Rest | Water everything | **Never** water leaves in full sun |

## A small program

Text like `water(bed)` sits inside a line. Longer code has its own box and scrolls sideways:

```kotlin
fun water(beds: List<Bed>) {
    for (bed in beds) {
        if (bed.isDry) bed.pour(litres = 10) // a long line that goes on past the edge of the screen
    }
}
```

## Pictures

Reader never loads anything from the internet. A picture that lies elsewhere shows only its description:

![Rows of beans in the morning sun](https://example.org/beans.jpg)

## Small things

~~Crossed out~~, H<sub>2</sub>O, 20 m<sup>2</sup>, <mark>marked</mark>, press <kbd>Enter</kbd>, and a footnote[^frost].

<script>document.body.innerHTML = "This must never appear";</script>

Other scripts: Straße, Ελλάδα, Привет, 日本語, العربية.

---

## Long reading

The garden behind the house was never large, but it was laid out by someone who thought in rooms. A hedge divided the vegetables from the flowers, and a path of old bricks led from the kitchen door to the water butt, so that nobody had to step on wet grass before breakfast.

In spring the first thing to wake was the rhubarb. It pushed up red fists through the straw, days before anything else dared to, and by the end of April its leaves were wide enough to shelter a cat. The cat knew this and used it.

Summer was work. The beans had to be tied, the lettuce shaded, the tomatoes turned toward the light. Every evening ended with two cans of water and a slow walk along the beds, and with the small discoveries that such walks bring: a first flower on the pumpkin, a snail under the wrong leaf, a ripe tomato that had hidden for a week.

Autumn gave everything back at once. Jars filled the shelf above the stove, and the last apples were wrapped in newspaper and carried down to the cellar. When the first frost came, the beds were already covered, and the notebook was closed until the rhubarb would wake again.

### The end

If you leave now and come back later, Reader opens this file at the same place.

[^frost]: In the Alps, the last frost can come as late as June. The arrow leads back.
