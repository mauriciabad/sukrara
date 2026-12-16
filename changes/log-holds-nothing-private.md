---
apps: [android]
kind: fix
---
- **The diagnostic log holds nothing private** ([#330](https://github.com/mauriciabad/sukrara/issues/330)): it could keep a
  pen's serial number with the dose, a sensor's number, some Libre 3 values and a private site's address. It never left the
  phone by itself. Now none of them go in, and the old log is deleted.
