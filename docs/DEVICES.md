# Connecting solar, pumps, aeration and feeders

Farmeez Hub can show and record what your power system, pumps, aerators and
feeders are doing, and send an alert when something stops. It works on the
farm network without internet.

**The Hub only watches.** It does not switch pumps, aerators or feeders. Keep
life support (such as pond aeration) wired so that it runs without the Hub, and
use a separate alarm for anything where a missed message could kill stock.
Mains and battery wiring is work for a qualified electrician.

## How it works

A small controller (for example an ESP32) or a script reads the equipment and
sends one flat JSON message every minute or so:

- **MQTT:** publish to `farm/<serial>/sensors`
- **HTTP:** `POST /api/sensors?serial=<serial>` with the `X-Ingest-Key` header

```json
{"battery_soc_pct": 82, "pv_w": 2150, "load_w": 640, "grid_on": true,
 "pump1_on": true, "aerator_on": true, "air_pressure_kpa": 18.5,
 "feeder_level_pct": 60}
```

Send only the fields you have. `true`/`false` and `1`/`0` both work for on/off
fields. Any other numeric field is stored too, shown under its own name.

## Field names

| Field | Meaning | Unit |
|---|---|---|
| `battery_soc_pct` | Battery charge | % |
| `battery_v`, `battery_w`, `battery_temp_c` | Battery voltage, power, temperature | V, W, °C |
| `pv_w`, `pv_kwh_today` | Solar power now, energy today | W, kWh |
| `load_w`, `load_kwh_today` | Power in use now, energy used today | W, kWh |
| `grid_w`, `grid_kwh_today` | Power and energy taken from the grid | W, kWh |
| `grid_on` | Grid supply is present | on/off |
| `pump1_on`, `pump2_on` | Pump is running | on/off |
| `pump1_w`, `pump2_w` | Pump power | W |
| `aerator_on` | Aerator or blower is running | on/off |
| `air_pressure_kpa` | Air line pressure | kPa |
| `water_level_pct`, `flow_l_min` | Water level and flow | %, L/min |
| `feeder_on` | Feeder is running | on/off |
| `feeder_level_pct`, `feed_today_kg` | Feed left in the feeder, feed given today | %, kg |

Fields ending in `_today` should start again from 0 each day.

More than two pumps: give each controller its own serial, for example
`pond-a` and `pond-b`.

Measure whether a pump is **running** (current sensor or flow switch), not only
whether its relay was switched on. A relay can be on while the pump is stuck.

## Alerts

In **Sensors → Alert limits**, choose "Alert when off" for a pump, aerator or
grid supply, or a minimum for battery charge, air pressure or feeder level. The
Hub also alerts when a controller stops reporting.

## Reading an inverter or battery

Many inverters and battery systems have a serial, RS485 or Bluetooth port. The
[ESPHome](https://esphome.io) community publishes readers for several models,
which can send their values over MQTT. Check that a reader supports your exact
model, and start read-only. These projects are separate from Farmeez and we
have not tested them all. If you get one working, please open an issue with the
model and your settings so others can use it.
