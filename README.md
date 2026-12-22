<p align="center">
  <img src="assets/farmeez-wordmark.png" alt="Farmeez, farming made easier (ทำเกษตรให้ง่ายขึ้น)" width="440">
</p>

<h1 align="center">Farmeez</h1>

<p align="center"><b>Better tools. Stronger farms. A more sustainable future.</b> · ทำเกษตรให้ง่ายขึ้น</p>

<p align="center">
  <a href="actions/workflows/server-ci.yml"><img alt="Server CI" src="https://github.com/Big-John-Farms/farmeez/actions/workflows/server-ci.yml/badge.svg"></a>
  <a href="actions/workflows/android-ci.yml"><img alt="Android CI" src="https://github.com/Big-John-Farms/farmeez/actions/workflows/android-ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/License-MIT-green.svg"></a>
  <img alt="Platforms" src="https://img.shields.io/badge/Android%20%7C%20Docker-compatible-brightgreen">
  <img alt="Languages" src="https://img.shields.io/badge/Thai%20%7C%20English-localized-blue">
</p>

**Free, open-source farm management software helping make modern agricultural technology accessible to small-scale farmers.**

Farmeez is an independent agricultural software project built around a simple idea: every farmer should have access to useful, practical technology, regardless of the size of their farm or their financial resources.

Our initial focus is on the needs and realities of small-scale farmers in Thailand. We want to make modern farm-management tools, record-keeping and environmental monitoring more accessible without expensive subscriptions, complicated systems or dependence on continuous internet connectivity.

Farmeez is independently developed and maintained. It is free and open source, with no subscription required.

**Technology should make farming easier, not create another barrier to entry.**

---

## Our mission

### Making modern farming accessible to everyone.

Agriculture is changing. Better records, environmental monitoring, resource management and informed decisions can help farmers operate more efficiently, reduce unnecessary costs and build more resilient farming businesses.

Yet many agricultural software solutions are designed for large commercial operations, assume reliable internet connectivity, require expensive subscriptions or are simply too complicated for everyday use.

Small-scale farmers should not be left behind.

Farmeez aims to help close this gap by providing practical, accessible digital tools that farmers can use to organize their operations and better understand what is happening on their farms.

We believe useful agricultural technology should be affordable, understandable and available to the people who need it.

## What Farmeez provides

Farmeez focuses on the everyday work of managing a farm.

- **Farm management** — organize crops, livestock, equipment, inventory, fields, buildings and other farm assets.
- **Record-keeping** — maintain activity histories, work records, photographs and observations.
- **Task organization** — manage daily work, recurring tasks, schedules and responsibilities.
- **Environmental monitoring** — connect sensors, monitor conditions, review readings and receive alerts.
- **Resource awareness** — build a clearer picture of farm operations and how resources are being used.
- **Farm data ownership** — keep operational records under the farmer's control.

The objective is not to make farming dependent on technology. It is to give farmers useful tools that support their own knowledge, experience and decisions.

## Designed around real farming conditions

Technology is only useful when people can actually use it.

Farmeez follows several important design principles.

| Principle            | Our approach                                     |
| -------------------- | ------------------------------------------------ |
| Accessibility        | Practical workflows, straightforward interfaces and Thai-language support. |
| Affordability        | Free software with no subscription requirement. |
| Offline capability   | Essential farm operations should not depend on continuous internet access. |
| Local ownership      | Farmers retain control of their own farm data. |
| Practical technology | Features should solve real problems rather than add unnecessary complexity. |
| Sustainability       | Better information and monitoring can support more efficient resource use. |
| Open development     | Transparent source code, documented architecture and community contributions. |

We want Farmeez to be useful on an ordinary Android phone and capable of running on affordable, low-power hardware already available to many farms.

Advanced technology should be an opportunity, not a requirement.

## The Farmeez platform

Farmeez currently consists of two main applications.

### Farmeez Go — Mobile farm management

An Android application designed to accompany farmers in the field.

Current functionality includes:

- Farm assets and inventory.
- Plants, animals, equipment and fields.
- QR identification and scanning.
- Activities and historical records.
- Tasks, reminders and notifications.
- Worker records.
- Photographs and location information.
- Reports and local backups.

The app works on its own without a signal. It can also be connected to a Farmeez Hub on the same network by scanning a QR code.

**Current status:** in development, offline first. Not yet field-tested on a working farm.

### Farmeez Hub — Farm management server

A self-hosted backend and web application for managing farm operations.

Current functionality includes:

- Farm management dashboard.
- Tasks and recurring schedules.
- Worker access and PIN authentication.
- Asset records and QR identification.
- Sensor monitoring and historical readings.
- Configurable environmental alerts.
- MQTT and HTTP sensor integration.
- Solar, battery, pump, aerator and feeder monitoring ([how to connect](docs/DEVICES.md)).
- Home Assistant integration.
- Automated database and photo backups, with restore and undo from the web page.
- Stock with a history of every move, simple money records and a simple sale record.
- Treatment holds that warn before an animal or crop under a hold is sold.
- Calendar by day, week and month, and a large-screen board for a TV.

The Hub runs as a Docker-based installation on a Linux machine on the farm network. Its web application opens in the browser of any computer, tablet or phone on that network.

**Current status:** Beta 0.1.

### Connected farm management

Our architectural goal is to bring mobile farm management, centralized records and environmental monitoring together into one coherent platform.

The Android application works on its own, and can synchronize with a Hub on the farm network. Records made without a signal are sent when the phone is back in range. This is new and has not been field-tested yet.

See [Architecture](docs/ARCHITECTURE.md) and [Sync Contract](docs/SYNC-CONTRACT.md).

---

## Sustainability through better information

We believe sustainable agriculture is supported by better decisions, not simply more technology.

A farm that can maintain useful records, monitor important environmental conditions and understand its operations is better equipped to identify inefficiencies and make informed improvements.

Farmeez aims to provide practical tools that support:

- Monitoring environmental conditions.
- Recording agricultural activities and production history.
- Improving visibility into farm operations.
- Supporting more organized farm management.
- Helping farmers make better use of their own knowledge and experience.

Software alone cannot solve the challenges facing agriculture. Local conditions, farming practices, experience and agricultural expertise remain essential.

Our aim is to give farmers tools that help them apply their knowledge more effectively.

## Built for Thailand, useful everywhere

Thailand has a large and diverse agricultural community, including many small family-run farms.

Farmeez is being developed with these realities in mind:

- Thai and English language support.
- Thai agricultural measurements, including rai, ngan and square wah.
- Affordable Android devices.
- Local farm networks and inexpensive Linux servers.
- Intermittent or unavailable internet connectivity.
- Practical workflows suited to everyday farm operations.

Although Thailand is our initial focus, the underlying platform is designed to be generic and adaptable to different agricultural environments.

Our ambition is to build something useful to small-scale farmers throughout Southeast Asia and beyond.

---

## Free and open source

Farmeez is an independently developed open-source project.

The software in this repository is released under the MIT License.

We want farmers, developers, agricultural organizations and researchers to be able to inspect, use, adapt and improve the software.

Our commitments to the project are:

- No subscription is required to use the software.
- No mandatory cloud account or proprietary hosting service.
- Self-hosting and local operation are first-class deployment options.
- Farm records remain under the operator's control.
- Open interfaces support integration with other agricultural and monitoring systems.
- Third-party dependencies retain their respective licenses.

The priority remains making useful agricultural technology accessible to farmers.

This repository contains the full source code. Its license and terms are documented in LICENSE.

The project is not affiliated with any government agricultural agency.

## Technology

Farmeez uses established open-source technologies.

| Component             | Technology                 |
| --------------------- | -------------------------- |
| Android application   | Kotlin, Jetpack Compose    |
| Local mobile database | Room                       |
| Backend API           | Python, FastAPI            |
| Database              | PostgreSQL                 |
| Web application       | React, TypeScript, Vite    |
| Deployment            | Docker Compose             |
| Reverse proxy         | Caddy                      |
| Sensor communication  | MQTT, HTTP                 |
| Sensor ecosystem      | Home Assistant integration |

We prioritize maintainable architecture, reliable data storage, security and straightforward deployment.

## Current development status

Farmeez is actively under development. The following table describes the current state of the open-source applications.

| Component                      | Status             |
| ------------------------------ | ------------------ |
| Farmeez Go Android application | In development     |
| Farmeez Hub web application    | Beta 0.1           |
| Farm asset management          | Implemented        |
| Activities and task management | Implemented        |
| QR identification              | Implemented        |
| Sensor monitoring and alerts   | Implemented in Hub |
| Solar, pump and feeder monitoring | Implemented in Hub, not yet tested on real hardware |
| Thai and English support       | Implemented        |
| Local backups                  | Implemented        |
| Android-to-Hub synchronization | In testing         |

Development priorities include reliability, security, usability, accessibility, documentation and making the existing applications easier to install and maintain.

For a detailed breakdown of implemented functionality, see the [Feature Map](docs/FEATURE-MAP.md). For what comes next, see the [Roadmap](docs/ROADMAP.md).

## Contributing

Farmeez is an independently maintained project. Contributions that help make agricultural technology more accessible are welcome.

We are particularly interested in contributions involving:

- Agricultural workflows and practical farm-management requirements.
- Thai-language translation and localization.
- Mobile usability and accessibility.
- Sensor integrations and environmental monitoring.
- Offline-first software architecture.
- Security, reliability and data protection.
- Documentation and installation improvements.
- Agricultural knowledge and sustainable farming practices.

We believe useful agricultural software benefits from the involvement of people who understand both technology and farming.

If you are a farmer, developer, agricultural researcher or organization interested in helping, contributions and constructive feedback are welcome.

Please open an issue to discuss substantial changes before submitting a pull request.

## Getting started

### Farmeez Hub

Requirements: a compatible Linux machine and Docker.

```
cd server
./install.sh
```

Once installed, open the server address in a browser and create the owner account.

See [Hub Installation and Documentation](server/README.md).

### Farmeez Go

Requirements: JDK 21 and Android SDK 35.

```
cd android
./gradlew --no-daemon assembleDebug
```

See [Android Application Documentation](android/README.md).

---

## The bigger picture

We started Farmeez with a simple belief:

**Good agricultural technology should be accessible to every farmer, not just the largest or wealthiest operations.**

We want to help make modern farm management practical for ordinary people — giving farmers better ways to organize their work, monitor their land, understand their operations and make informed decisions.

This is a long-term effort. There is much to build, learn and improve.

Every useful feature, every contribution and every improvement to accessibility brings us closer to that goal.

**Better tools. Stronger farms. A more sustainable future.**

---

**Farmeez** · Farming made easier.
ทำเกษตรให้ง่ายขึ้น

[Source Code](https://github.com/Big-John-Farms/farmeez) · [Issues](https://github.com/Big-John-Farms/farmeez/issues) · MIT License
