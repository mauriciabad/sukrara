---
apps: [android]
kind: fix
---
- **A phone that restarts in the night and stays locked no longer keeps quiet about a sensor's end**: where Sukrara can't read before
  the first unlock, it rings once as *No data · unlock your phone* also when the sensor's end has passed. Where *No data* is off for
  the night, that waits for the morning if *Sensor ended* had already shown without sound (#362).
- **Home no longer says two things about a sensor that ended**: *past its end* goes once the card says *Sensor ended* (#362).
