package com.airline.ticket.flight;

import com.airline.ticket.common.BusinessException;
import com.airline.ticket.common.PageResult;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class FlightService {
    private final FlightMapper flightMapper;
    private final FlightInventoryMapper inventoryMapper;
    private final FlightCacheService flightCacheService;

    public FlightService(FlightMapper flightMapper, FlightInventoryMapper inventoryMapper) {
        this(flightMapper, inventoryMapper, FlightCacheService.noop());
    }

    @Autowired
    public FlightService(FlightMapper flightMapper,
                         FlightInventoryMapper inventoryMapper,
                         FlightCacheService flightCacheService) {
        this.flightMapper = flightMapper;
        this.inventoryMapper = inventoryMapper;
        this.flightCacheService = flightCacheService;
    }

    public PageResult<FlightVO> search(String departureCity, String arrivalCity, LocalDate date, int page, int size) {
        int safePage = PageResult.clampPage(page);
        int safeSize = PageResult.clampSize(size);
        return flightCacheService.getSearch(departureCity, arrivalCity, date, safePage, safeSize, () -> {
            LambdaQueryWrapper<Flight> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(Flight::getStatus, "SCHEDULED")
                    .gt(Flight::getDepartureTime, LocalDateTime.now());
            if (StringUtils.hasText(departureCity)) {
                wrapper.eq(Flight::getDepartureCity, departureCity);
            }
            if (StringUtils.hasText(arrivalCity)) {
                wrapper.eq(Flight::getArrivalCity, arrivalCity);
            }
            if (date != null) {
                wrapper.ge(Flight::getDepartureTime, date.atStartOfDay())
                        .lt(Flight::getDepartureTime, date.plusDays(1).atStartOfDay());
            }
            wrapper.orderByAsc(Flight::getDepartureTime);
            Page<Flight> result = flightMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
            List<FlightVO> records = result.getRecords().stream().map(this::toVO).toList();
            return new PageResult<>(result.getTotal(), records);
        });
    }

    public FlightVO detail(Long id) {
        return flightCacheService.getDetail(id, () -> toVO(requireFlight(id)));
    }

    public List<String> cities() {
        return flightCacheService.getCities(flightMapper::selectCities);
    }

    public Flight requireFlight(Long id) {
        Flight flight = flightMapper.selectById(id);
        if (flight == null) {
            throw new BusinessException("航班不存在");
        }
        return flight;
    }

    public FlightInventory requireInventory(Long flightId, String cabinType) {
        FlightInventory inventory = inventoryMapper.selectOne(new LambdaQueryWrapper<FlightInventory>()
                .eq(FlightInventory::getFlightId, flightId)
                .eq(FlightInventory::getCabinType, cabinType));
        if (inventory == null) {
            throw new BusinessException("舱位不存在");
        }
        return inventory;
    }

    public void lockSeats(Long flightId, String cabinType, int qty) {
        int updated = inventoryMapper.lockSeats(flightId, cabinType, qty);
        if (updated == 0) {
            throw new BusinessException("余票不足");
        }
        flightCacheService.evictFlightAfterCommit(flightId, false);
    }

    public void releaseSeats(Long flightId, String cabinType, int qty) {
        inventoryMapper.releaseSeats(flightId, cabinType, qty);
        flightCacheService.evictFlightAfterCommit(flightId, false);
    }

    @Transactional
    public FlightVO create(FlightSaveReq req) {
        if (!StringUtils.hasText(req.flightNo()) || req.departureTime() == null || req.arrivalTime() == null
                || req.economyPrice() == null || req.economySeats() == null
                || req.businessPrice() == null || req.businessSeats() == null) {
            throw new BusinessException(400, "航班信息不完整");
        }
        Flight flight = new Flight();
        apply(flight, req);
        flight.setStatus("SCHEDULED");
        flightMapper.insert(flight);
        insertInventory(flight.getId(), "ECONOMY", req.economyPrice(), req.economySeats());
        insertInventory(flight.getId(), "BUSINESS", req.businessPrice(), req.businessSeats());
        flightCacheService.evictFlightAfterCommit(flight.getId(), true);
        return toVO(flight);
    }

    @Transactional
    public FlightVO update(Long id, FlightSaveReq req) {
        Flight flight = requireFlight(id);
        apply(flight, req);
        // Bookings adjust inventory before inserting tickets (which take a shared
        // lock on the flight row for the FK). Keep the same lock order here to
        // avoid an inventory/flight lock cycle.
        FlightInventory economy = prepareInventoryUpdate(id, "ECONOMY", req.economyPrice(), req.economySeats());
        FlightInventory business = prepareInventoryUpdate(id, "BUSINESS", req.businessPrice(), req.businessSeats());
        if (economy != null) inventoryMapper.updateById(economy);
        if (business != null) inventoryMapper.updateById(business);
        flightMapper.updateById(flight);
        flightCacheService.evictFlightAfterCommit(id, true);
        return toVO(flight);
    }

    public void updateStatus(Long id, String status) {
        Flight flight = requireFlight(id);
        flight.setStatus(status);
        flightMapper.updateById(flight);
        flightCacheService.evictFlightAfterCommit(id, false);
    }

    public PageResult<FlightVO> adminList(int page, int size) {
        Page<Flight> result = flightMapper.selectPage(
                new Page<>(PageResult.clampPage(page), PageResult.clampSize(size)),
                new LambdaQueryWrapper<Flight>().orderByDesc(Flight::getDepartureTime));
        return new PageResult<>(result.getTotal(), result.getRecords().stream().map(this::toVO).toList());
    }

    private void apply(Flight flight, FlightSaveReq req) {
        if (req.flightNo() != null) {
            flight.setFlightNo(req.flightNo());
        }
        if (req.airline() != null) {
            flight.setAirline(req.airline());
        }
        if (req.departureCity() != null) {
            flight.setDepartureCity(req.departureCity());
        }
        if (req.arrivalCity() != null) {
            flight.setArrivalCity(req.arrivalCity());
        }
        if (req.departureAirport() != null) {
            flight.setDepartureAirport(req.departureAirport());
        }
        if (req.arrivalAirport() != null) {
            flight.setArrivalAirport(req.arrivalAirport());
        }
        if (req.departureTime() != null) {
            flight.setDepartureTime(req.departureTime());
        }
        if (req.arrivalTime() != null) {
            flight.setArrivalTime(req.arrivalTime());
        }
        if (req.aircraftType() != null) {
            flight.setAircraftType(req.aircraftType());
        }
    }

    private void insertInventory(Long flightId, String cabin, BigDecimal price, Integer seats) {
        FlightInventory inventory = new FlightInventory();
        inventory.setFlightId(flightId);
        inventory.setCabinType(cabin);
        inventory.setPrice(price);
        inventory.setTotalSeats(seats);
        inventory.setAvailableSeats(seats);
        inventory.setVersion(0);
        inventoryMapper.insert(inventory);
    }

    private FlightInventory prepareInventoryUpdate(Long flightId, String cabin, BigDecimal price, Integer seats) {
        if (price == null && seats == null) {
            return null;
        }
        // Always lock the current row, including price-only edits, so this update
        // cannot write an available-seat count read before a concurrent booking/refund.
        FlightInventory inventory = inventoryMapper.selectForUpdate(flightId, cabin);
        if (inventory == null) {
            throw new BusinessException("舱位不存在");
        }
        if (price != null) {
            inventory.setPrice(price);
        }
        if (seats != null) {
            int sold = inventory.getTotalSeats() - inventory.getAvailableSeats();
            if (seats < sold) {
                throw new BusinessException("总座位数不能少于已售座位数");
            }
            inventory.setTotalSeats(seats);
            inventory.setAvailableSeats(seats - sold);
        }
        return inventory;
    }

    private FlightVO toVO(Flight flight) {
        Map<String, FlightInventory> inventoryMap = inventoryMapper.selectList(new LambdaQueryWrapper<FlightInventory>()
                        .eq(FlightInventory::getFlightId, flight.getId()))
                .stream().collect(Collectors.toMap(FlightInventory::getCabinType, i -> i));
        FlightVO vo = new FlightVO();
        vo.setId(flight.getId());
        vo.setFlightNo(flight.getFlightNo());
        vo.setAirline(flight.getAirline());
        vo.setDepartureCity(flight.getDepartureCity());
        vo.setArrivalCity(flight.getArrivalCity());
        vo.setDepartureAirport(flight.getDepartureAirport());
        vo.setArrivalAirport(flight.getArrivalAirport());
        vo.setDepartureTime(flight.getDepartureTime());
        vo.setArrivalTime(flight.getArrivalTime());
        vo.setAircraftType(flight.getAircraftType());
        vo.setStatus(flight.getStatus());
        FlightInventory economy = inventoryMap.get("ECONOMY");
        FlightInventory business = inventoryMap.get("BUSINESS");
        if (economy != null) {
            vo.setEconomyPrice(economy.getPrice());
            vo.setEconomyAvailable(economy.getAvailableSeats());
            vo.setEconomyTotal(economy.getTotalSeats());
        }
        if (business != null) {
            vo.setBusinessPrice(business.getPrice());
            vo.setBusinessAvailable(business.getAvailableSeats());
            vo.setBusinessTotal(business.getTotalSeats());
        }
        return vo;
    }

    public record FlightSaveReq(
            String flightNo,
            String airline,
            String departureCity,
            String arrivalCity,
            String departureAirport,
            String arrivalAirport,
            LocalDateTime departureTime,
            LocalDateTime arrivalTime,
            String aircraftType,
            BigDecimal economyPrice,
            Integer economySeats,
            BigDecimal businessPrice,
            Integer businessSeats) {}
}
