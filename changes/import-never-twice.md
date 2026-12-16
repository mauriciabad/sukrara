---
apps: [android]
kind: fix
---
- **Import history never doubles a bolus or a meal, and never drops one**: after importing from CareLink, boluses and meals could show twice, minutes or hours apart, when the pump's clock wasn't the phone's. Sukrara now finds the pump's clock from the same entries it already has, and leaves a pump out rather than guess. Two equal boluses a few minutes apart stay two (one could be lost before). The same goes for LibreView's file after a trip, and for a Nightscout site after an import. **If your history has doubles, open Import history and download from CareLink once more: it corrects them**, and says how many.
