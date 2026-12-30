package com.favorifoto.queue.service;

import com.favorifoto.queue.config.ClockConfig;
import com.favorifoto.queue.domain.scheduler.RoomScheduler;
import com.favorifoto.queue.domain.scheduler.RoomScheduler.FixedReservation;
import com.favorifoto.queue.entity.Booking;
import com.favorifoto.queue.entity.BookingPackage;
import com.favorifoto.queue.entity.Listing;
import com.favorifoto.queue.entity.ListingStatus;
import com.favorifoto.queue.entity.OperatingDay;
import com.favorifoto.queue.entity.Room;
import com.favorifoto.queue.entity.Session;
import com.favorifoto.queue.entity.Studio;
import com.favorifoto.queue.repo.BookingPackageRepository;
import com.favorifoto.queue.repo.BookingRepository;
import com.favorifoto.queue.repo.ListingRepository;
import com.favorifoto.queue.repo.RoomRepository;
import com.favorifoto.queue.repo.SessionRepository;
import com.favorifoto.queue.repo.StudioRepository;
import com.favorifoto.queue.service.RoomQueueBridge.RoomEvaluation;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gated public Cinema-style Booking App directory & showcase projection (Ticket 07).
 * Reads live per-Room Wait Estimates, Themes, and Packages straight from each Studio's live queue
 * (zero duplicated data, zero Guest/Staff PII) and enforces {@code BOOKING_APP_ENABLED} +
 * {@code APPROVED && visible} gating with 404 everywhere when off or hidden.
 */
@Service
public class PublicListingService {
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    private static final int GRID_MINUTES = 5;
    private static final int LEAD_TOTAL_MINUTES = GuestBookingService.LEAD_MINUTES + 2;

    private final boolean bookingAppEnabled;
    private final ListingRepository listings;
    private final StudioRepository studios;
    private final RoomRepository rooms;
    private final RoomThemeService themes;
    private final BookingPackageRepository packages;
    private final BookingRepository bookings;
    private final SessionRepository sessions;
    private final OperatingDayService operatingDays;
    private final RoomQueueBridge queueBridge;
    private final RoomReservationService roomReservations;
    private final QueueSweepService queueSweep;
    private final ListingService listingService;
    private final Clock clock;

    public PublicListingService(
            @Value("${app.booking-app-enabled:false}") boolean bookingAppEnabled,
            ListingRepository listings,
            StudioRepository studios,
            RoomRepository rooms,
            RoomThemeService themes,
            BookingPackageRepository packages,
            BookingRepository bookings,
            SessionRepository sessions,
            OperatingDayService operatingDays,
            RoomQueueBridge queueBridge,
            RoomReservationService roomReservations,
            QueueSweepService queueSweep,
            ListingService listingService,
            Clock clock) {
        this.bookingAppEnabled = bookingAppEnabled;
        this.listings = listings;
        this.studios = studios;
        this.rooms = rooms;
        this.themes = themes;
        this.packages = packages;
        this.bookings = bookings;
        this.sessions = sessions;
        this.operatingDays = operatingDays;
        this.queueBridge = queueBridge;
        this.roomReservations = roomReservations;
        this.queueSweep = queueSweep;
        this.listingService = listingService;
        this.clock = clock;
    }

    /** Pure visibility gate: public ONLY when BOOKING_APP_ENABLED=true and Listing is APPROVED + visible. */
    public static boolean isPubliclyDiscoverable(boolean appEnabled, Listing listing) {
        return appEnabled
                && listing != null
                && listing.getStatus() == ListingStatus.APPROVED
                && listing.isVisible();
    }

    @Transactional
    public Map<String, Object> listPublicStudios(String queryRaw, String districtRaw, String cityRaw) {
        requireEnabled();
        Instant now = Instant.now(clock);
        String query = normalize(queryRaw);
        String districtFilter = normalize(districtRaw);
        String cityFilter = normalize(cityRaw);

        List<Listing> approved = listings.findByStatusAndVisibleTrueOrderByUpdatedAtDescIdDesc(ListingStatus.APPROVED);
        TreeSet<String> allDistricts = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        List<Map<String, Object>> results = new ArrayList<>();

        for (Listing l : approved) {
            if (!l.getDistrict().isBlank()) allDistricts.add(l.getDistrict().trim());
            if (!districtFilter.isEmpty() && !normalize(l.getDistrict()).equals(districtFilter)) continue;
            if (!cityFilter.isEmpty() && !normalize(l.getCity()).equals(cityFilter)) continue;

            Studio studio = studios.findById(l.getStudioId()).orElse(null);
            if (studio == null) continue;

            Map<String, Object> card = projectStudio(l, studio, now, false);
            if (!query.isEmpty() && !matchesQuery(l, studio, card, query)) continue;
            results.add(card);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", true);
        out.put("serverNow", now.toString());
        out.put("districts", new ArrayList<>(allDistricts));
        out.put("studios", results);
        return out;
    }

    @Transactional
    public Map<String, Object> getPublicStudio(long listingId) {
        requireEnabled();
        Listing listing = listings.findById(listingId).orElse(null);
        if (!isPubliclyDiscoverable(bookingAppEnabled, listing)) {
            throw notFound();
        }
        Studio studio = studios.findById(listing.getStudioId()).orElseThrow(PublicListingService::notFound);
        return projectStudio(listing, studio, Instant.now(clock), true);
    }

    private void requireEnabled() {
        if (!bookingAppEnabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BOOKING_APP_DISABLED",
                    "Ứng dụng đặt lịch công khai hiện chưa mở");
        }
    }

    private Map<String, Object> projectStudio(Listing l, Studio studio, Instant now, boolean detailed) {
        OperatingDay day = operatingDays.getOrCreateToday(studio.getId());
        day = queueSweep.sweepStudioDay(studio.getId(), day, now, false);

        List<Room> activeRooms = rooms.findByStudioIdAndActiveOrderByDisplayOrderAscIdAsc(studio.getId(), true);
        List<BookingPackage> activePackages = packages.findByStudioIdOrderByDisplayOrderAscIdAsc(studio.getId()).stream()
                .filter(BookingPackage::isActive)
                .toList();
        Map<Long, List<Map<String, Object>>> themesByRoom = themes.viewsByRoom(studio.getId());

        List<Session> daySessions = sessions
                .findByStudioIdAndOperatingDayIdOrderByScheduledStartAscSequenceOrderAscIdAsc(studio.getId(), day.getId());
        Map<Long, Booking> bookingsById = new HashMap<>();
        for (Booking b : bookings.findByStudioIdAndOperatingDayIdOrderByTicketNumberAscIdAsc(studio.getId(), day.getId())) {
            bookingsById.put(b.getId(), b);
        }

        Integer shortestWaitMin = null;
        Integer shortestWaitMax = null;
        boolean anyLiveOpen = false;
        List<Map<String, Object>> roomViews = new ArrayList<>(activeRooms.size());

        for (Room r : activeRooms) {
            RoomEvaluation eval = queueBridge.evaluateRoom(studio, day, r, bookingsById, daySessions, now);
            int minW = eval.waitForNewLive().minMinutes();
            int maxW = eval.waitForNewLive().maxMinutes();
            if (eval.acceptsLiveBooking()) {
                anyLiveOpen = true;
                if (shortestWaitMin == null || minW < shortestWaitMin) {
                    shortestWaitMin = minW;
                    shortestWaitMax = maxW;
                }
            }

            List<String> themeNames = themesByRoom.getOrDefault(r.getId(), List.of()).stream()
                    .map(m -> String.valueOf(m.getOrDefault("name", "")))
                    .filter(s -> !s.isBlank())
                    .toList();

            Map<String, Object> rv = new LinkedHashMap<>();
            rv.put("id", r.getId());
            rv.put("name", r.getName());
            rv.put("description", r.getDescription());
            rv.put("defaultDurationMinutes", r.getDefaultDurationMinutes());
            rv.put("waitRangeMin", minW);
            rv.put("waitRangeMax", maxW);
            rv.put("liveQueueOpen", eval.acceptsLiveBooking());
            rv.put("themes", detailed ? themesByRoom.getOrDefault(r.getId(), List.of()) : themeNames);

            if (detailed) {
                List<String> offered = offeredShowtimes(day, r, eval, SessionDurationPolicy.single(r), now);
                rv.put("offeredFixedStarts", offered);
                rv.put("nextFixedStart", offered.isEmpty() ? null : offered.get(0));
            }
            roomViews.add(rv);
        }

        Long startingPrice = activePackages.stream()
                .map(BookingPackage::getPriceVnd)
                .min(Long::compareTo)
                .orElse(null);

        List<String> galleryUrls = listingService.readGalleryKeys(l.getGalleryJson()).stream()
                .map(listingService::publicImageUrl)
                .filter(u -> u != null)
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", l.getId());
        out.put("studioName", studio.getName());
        out.put("bookingCode", studio.isOnlineBookingEnabled() ? studio.getBookingCode() : null);
        out.put("onlineBookingEnabled", studio.isOnlineBookingEnabled() && studio.getBookingCode() != null);
        out.put("tagline", l.getTagline());
        out.put("address", l.getAddress());
        out.put("district", l.getDistrict());
        out.put("city", l.getCity());
        out.put("description", l.getDescription());
        out.put("coverImageUrl", listingService.publicImageUrl(l.getCoverImageKey()));
        out.put("galleryUrls", galleryUrls);
        out.put("openTime", HHMM.format(day.getOpenTime()));
        out.put("closeTime", HHMM.format(day.getCloseTime()));
        out.put("startingPriceVnd", startingPrice);
        out.put("shortestWaitMin", shortestWaitMin);
        out.put("shortestWaitMax", shortestWaitMax);
        out.put("liveQueueOpen", anyLiveOpen);
        out.put("rooms", roomViews);
        if (detailed) {
            out.put("packages", activePackages.stream().map(OnlineBookingSettingsService::toView).toList());
            out.put("serverNow", now.toString());
        }
        return out;
    }

    private List<String> offeredShowtimes(
            OperatingDay day, Room room, RoomEvaluation eval, int durationMinutes, Instant now) {
        ZonedDateTime earliest = now.atZone(ClockConfig.STUDIO_ZONE).plusMinutes(LEAD_TOTAL_MINUTES);
        if (!earliest.toLocalDate().equals(day.getDayDate())) return List.of();
        int fromNow = (earliest.getHour() * 60 + earliest.getMinute()) / GRID_MINUTES * GRID_MINUTES + GRID_MINUTES;
        int from = Math.max(BookingPlacement.toMinutes(day.getOpenTime()), fromNow);
        List<FixedReservation> activeRes = roomReservations.findActiveReservations(day, room.getId());
        return RoomScheduler.offeredFixedStarts(
                        from,
                        BookingPlacement.toMinutes(day.getCloseTime()),
                        eval.safeTimeline().liveQueueEndMinute(),
                        durationMinutes,
                        room.getChangeoverMinutes(),
                        room.getMaxFixedPerHour(),
                        activeRes)
                .stream()
                .limit(6)
                .map(m -> String.format("%02d:%02d", m / 60, m % 60))
                .toList();
    }

    private static boolean matchesQuery(Listing l, Studio studio, Map<String, Object> card, String query) {
        if (normalize(studio.getName()).contains(query)) return true;
        if (normalize(l.getTagline()).contains(query)) return true;
        if (normalize(l.getAddress()).contains(query)) return true;
        if (normalize(l.getDistrict()).contains(query)) return true;
        if (normalize(l.getCity()).contains(query)) return true;
        if (normalize(l.getDescription()).contains(query)) return true;
        Object roomsObj = card.get("rooms");
        if (roomsObj instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> rm) {
                    if (normalize(String.valueOf(rm.get("name"))).contains(query)) return true;
                    Object ths = rm.get("themes");
                    if (ths instanceof List<?> tList) {
                        for (Object t : tList) {
                            if (normalize(String.valueOf(t)).contains(query)) return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND", "Không tìm thấy Studio này");
    }
}
