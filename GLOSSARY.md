# Favori Foto

Multi-studio queue and operations platform where each photo studio manages its own rooms, bookings, turns, shifts, and cleaning schedules while guests follow their queue status from a QR link.

## Language

### Organization & People

**Studio**:
An isolated business workspace created at sign-up that owns its own **Rooms**, **Operating Days**, **Bookings**, **Shifts**, **Cleaning Tasks**, and team accounts.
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
A physical space within a **Studio**—carrying its name, description, backdrop/theme details, default session duration, and active/archived status—that hosts at most one active **Session** at a time.
_Avoid_: Option, room setup, booth, slot row

**Booking**:
A single **Guest** party's visit on an **Operating Day**, identified by one ticket number and one reusable **QR Link**, containing one or more **Sessions**.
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

**Cleaning Task**:
A recurring **Studio** upkeep checklist scheduled at a configurable interval during an **Operating Day**, tracked across devices as due, snoozed, or completed by **Staff**.
_Avoid_: Cleaning reminder, chore popup
