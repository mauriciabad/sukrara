---
apps: [android]
kind: fix
---
- **The *No data* alert rings again after you change whose glucose Sukrara reads.** If no new reading came after the
  change, it could stay silent for good, and nothing said so. For example: you set up your child's LibreLinkUp while their
  phone was off, saw their last hours on the graph, and nothing warned you that no more came. It could also happen after
  changing to another person's site or account, after signing out and in again, and with *Keep following*. Now it counts
  from the moment Sukrara starts to read them. A phone left like that gets its alert back by updating (#354).
- **A new source gets its full time before *No data* rings**: it counts from when the source starts, not from the last
  reading of the one before (#354).
