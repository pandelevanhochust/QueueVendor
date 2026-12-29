# Favori Foto

Multi-studio queue and operations platform where each photo studio manages its own rooms, bookings, turns, shifts, and staff tasks while guests join a live queue or book a fixed time for themselves, directly or through a shared booking app, and follow their queue status from a link.

## Language

### Organization & People

**Studio**:
An isolated business workspace created at sign-up that owns its own **Rooms**, **Operating Days**, **Bookings**, **Shifts**, **Tasks**, **Task Tags**, and team accounts.
_Avoid_: Tenant, workspace, company, account

**Owner Admin**:
The founding administrator created during **Studio** sign-up, with full authority over the **Studio**, including creating and removing **Co-Admins** and **Staff**.
_Avoid_: Manager, superadmin, owner

**Co-Admin**:
An administrator created by an **Owner Admin** to co-manage the same **Studio**, with full operational control over **Staff**, **Rooms**, reports, and overrides, but without authority over the **Owner Admin** or other **Co-Admins**.
_Avoid_: Manager, sub-admin, moderator

**Staff**:
A **Studio** team member created exclusively by an **Owner Admin** or **Co-Admin** (never self-registered) who operates the queue, books **Guests**, manages **Sessions**, and records **Shifts**.
_Avoid_: Employee, operator, user

**Platform Admin**:
A FavoriQueue team member who approves, rejects, or suspends **Listings**, with no access to a **Studio**'s queue or staff accounts.
_Avoid_: Superadmin, moderator, root

**Guest**:
A visitor to a **Studio** who holds a **Booking** and views their live queue status through a **QR Link**.
_Avoid_: Customer, client, user

### Scheduling & Operations

**Operating Day**:
A single studio calendar day with configurable opening and closing hours, its own sequential queue starting at ticket `#1`, and archived history once the day rolls over.
_Avoid_: Session day, board state, schedule

**Room**:
A physical space within a **Studio**—carrying its name, description, **Themes**, session length (flexible or fixed), and active/archived status—that hosts at most one active **Session** at a time.
_Avoid_: Option, room setup, booth, slot row

**Theme**:
A named look offered in one **Room**, with an optional preview image, that a **Guest** picks for a **Session**.
_Avoid_: Backdrop, concept, style

**Package**:
An offer a **Guest** chooses when booking online, made of a name, a **Shoot Count**, and a price.
_Avoid_: Plan, combo, product

**Shoot Count**:
The number of back-to-back shoots inside one **Session**; the **Session** length is their summed minutes rounded up to a multiple of five when there are two or more.
_Avoid_: Rounds, session count, turns

**Booking Link**:
A **Studio**'s public, replaceable address where **Guests** create their own **Live Bookings** or **Fixed-Time Bookings** for the current **Operating Day**; it is reached from the QR poster in the **Studio** or from the **Studio**'s **Listing**.
_Avoid_: QR Link, guest app link, store link

**Checkout**:
An unpaid online order with no ticket number that holds a time in a **Room** for a **Fixed-Time Booking** and holds no time for a **Live Booking**; an unconfirmed **Checkout** expires and closes automatically after ten minutes, and when payment is required it waits for payment confirmation before becoming a **Booking** on the **Queue Board**.
_Avoid_: Cart, pending booking, draft booking

**Booking**:
A single **Guest** party's visit on an **Operating Day**, created by **Staff** or through the **Booking Link** once payment is confirmed (or immediately when payment is off), identified by one ticket number and one reusable **QR Link**, containing one or more **Sessions**; it is either a **Live Booking** or a **Fixed-Time Booking**, and an unarrived `waiting` **Booking** closes automatically as `canceled` one hour past its estimated or scheduled time.
_Avoid_: Reservation, order, round group

**Live Booking**:
A **Booking** with no promised time, whose **Sessions** wait in the **Live Queue** of their **Room** and show a **Wait Estimate**.
_Avoid_: Walk-in, queue ticket, instant booking

**Fixed-Time Booking**:
A **Booking** whose **Sessions** each reserve a promised start time in their **Room**, honored within the **Arrival Window**.
_Avoid_: Fixed booking, reservation, appointment, slot booking

**Booking Source**:
Where a **Booking** came from: `staff` or `booking link` (including visits arriving from the **Booking App**).
_Avoid_: Channel, origin, referrer

**Session**:
A scheduled photo turn belonging to a **Booking** in a specific **Room** with a start time and duration, free of overlap with other active **Sessions** in the same **Room** or **Booking**; the start time is promised in a **Fixed-Time Booking** and only estimated in a **Live Booking** until the **Session** starts.
_Avoid_: Round, slot, turn

**Session Status**:
The lifecycle state of a **Session**: `waiting` (scheduled, not started), `on air` (currently shooting), `remind` (scheduled duration elapsed, ready to wrap up), `done` (completed), `canceled` (removed before starting), or `no-show` (**Guest** did not arrive).
_Avoid_: State, round status

**Live Queue**:
The ordered line of `waiting` **Sessions** from **Live Bookings** in one **Room** on an **Operating Day**, starting in ticket-number order and changed only by a **Missed Call**, a late **Fixed-Time Booking**, or **Staff**.
_Avoid_: Waitlist, line, backlog

**Arrival**:
The recorded moment a **Guest** is confirmed present at the **Studio**, required before any of their **Sessions** can be called.
_Avoid_: Check-in, attendance, presence

**Arrival Window**:
The minutes after a promised start time within which a **Fixed-Time Booking**'s **Session** may still begin on time and the **Guest** may still arrive, five by default.
_Avoid_: Grace period, buffer, tolerance

**Call**:
The request for an arrived **Guest** to enter a **Room** for their next **Session**; the **Session** stays `waiting` until **Staff** start it.
_Avoid_: Notify, summon, turn alert

**Missed Call**:
A **Call** that a **Guest** in the **Live Queue** did not answer in time; the first moves the **Session** back two places and the second makes it `no-show`.
_Avoid_: Skip, timeout

**Changeover**:
The minutes a **Room** needs between two **Sessions**, kept separate from the **Session** length.
_Avoid_: Buffer, cleaning time, gap

**Wait Estimate**:
The range of minutes a **Guest** is told to expect before their **Session** starts, recalculated whenever the **Room**'s queue changes.
_Avoid_: ETA, countdown, waiting time

**Queue Board**:
The **Staff** screen showing every **Room**'s current **Session**, **Live Queue**, and **Fixed-Time Bookings**, where **Staff** record **Arrivals** and call, start, and finish **Sessions**.
_Avoid_: Dashboard, admin board, kiosk

**QR Link**:
A persistent, guest-scoped link tied to a single **Booking** and **Studio** that remains active until 3 hours after the **Booking**'s final **Session** ends, showing live queue status, turn alerts, and post-visit rating/feedback without revealing other **Guests'** personal details.
_Avoid_: Guest token, ticket URL

**Shift**:
A **Staff** member's clock-in and clock-out attendance record on an **Operating Day**.
_Avoid_: Attendance, check-in

**Task**:
An operational checklist assigned by an **Owner Admin** or **Co-Admin** to a **Staff** member (or all **Staff**) on an **Operating Day**, categorized by at most one **Task Tag**, with persistable todo items, an optional due time or end-of-day deadline, and an optional recurring reminder interval.
_Avoid_: Cleaning task, cleaning reminder, chore popup

**Task Tag**:
A **Studio**-scoped colored label (starting with a removable default `Cleaning` tag) used to categorize **Tasks**, with at most one **Task Tag** per **Task**.
_Avoid_: Category, badge, cleaning type

### Discovery

**Booking App**:
The public site where **Guests** find approved **Studios** and open their **Booking Link**; it never stores its own copy of **Bookings** or **Wait Estimates**.
_Avoid_: Marketplace, directory, portal

**Listing**:
A **Studio**'s public profile in the **Booking App**, shown only while its **Listing Status** is `approved` and its **Owner Admin** has turned it on.
_Avoid_: Store page, shop, profile

**Listing Status**:
The review state of a **Listing**: `draft` (being prepared), `submitted` (awaiting review), `approved` (accepted), `rejected` (returned for changes), or `suspended` (withdrawn by a **Platform Admin**).
_Avoid_: Approval stage, verification state