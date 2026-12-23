---
apps: [android]
kind: fix
---
- **Import history no longer quiets No data.** Importing readings of the last hours while your sensor's had stopped could end
  *No data* or delay it once. It now goes by your sensor's own readings alone, on your phone and your followers'. They see what
  you imported once your sensor's next reading comes, or after 5 hours. The days Sukrara brings back from CareLink by itself
  count as an import too (#324).
