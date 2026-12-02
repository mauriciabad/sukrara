---
apps: [android]
kind: fix
---
- **A pen dose goes straight into its field**: reading your pen into Add treatment puts the dose in Rapid or Long-acting at once instead of counting up inside the field, and the read card's and the pen entry's amounts now roll from the old number to the new one (digits lined up, no width jump, no decimal popping in and out) instead of counting in 0.5u steps.
