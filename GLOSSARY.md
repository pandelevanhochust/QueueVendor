# Favori Foto

Multi-studio queue and operations platform where each photo studio manages its own rooms, bookings, turns, shifts, and staff tasks while guests book for themselves and follow their queue status from a link.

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
A **Studio**'s public, replaceable address where **Guests** create their own **Bookings** for the current **Operating Day**.
_Avoid_: QR Link, guest app link, store link

**Checkout**:
An unpaid online order that holds a time in a **Room** for a few minutes; it has no ticket number and becomes a **Booking** only when the **Guest** confirms payment.
_Avoid_: Cart, pending booking, draft booking

**Booking**:
A single **Guest** party's visit on an **Operating Day**, created by **Staff** or by the **Guest** through the **Booking Link**, identified by one ticket number and one reusable **QR Link**, containing one or more **Sessions**.
_Avoid_: Reservation, order, round group

**Session**:
A scheduled photo turn belonging to a **Booking** in a specific **Room** with a start time and duration, free of overlap with other active **Sessions** in the same **Room** or **Booking**.
_Avoid_: Round, slot, turn

**Session Status**:
The lifecycle state of a **Session**: `waiting` (scheduled, not started), `on air` (currently shooting), `remind` (scheduled duration elapsed, ready to wrap up), `done` (completed), `canceled` (removed before starting), or `no-show` (**Guest** did not arrive).
_Avoid_: State, round status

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
