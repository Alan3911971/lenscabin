package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Address;
import com.lenscabin.common.repository.AddressRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/addresses")
public class ApiAddressController {

    private final AddressRepository addrRepo;

    public ApiAddressController(AddressRepository addrRepo) {
        this.addrRepo = addrRepo;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long userId) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("addresses", addrRepo.findByUserIdOrderByIsDefaultDescCreatedAtDesc(userId));
        return ResponseEntity.ok(r);
    }

    @PostMapping("/save")
    public ResponseEntity<Map<String, Object>> save(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        // siteId：优先取 body，缺省 1（主站 lenscabin.com）
        Long siteId = body.get("siteId") != null ? Long.valueOf(body.get("siteId").toString()) : 1L;
        Long userId = Long.valueOf(body.get("userId").toString());
        Long id = body.get("id") != null ? Long.valueOf(body.get("id").toString()) : null;
        Address addr = id != null ? addrRepo.findById(id).orElse(new Address()) : new Address();
        addr.setSiteId(siteId);
        addr.setUserId(userId);
        addr.setConsignee((String)body.get("consignee"));
        addr.setPhone((String)body.get("phone"));
        addr.setRegion((String)body.get("region"));
        addr.setAddress((String)body.get("address"));
        boolean isDefault = body.containsKey("isDefault") && Boolean.parseBoolean(body.get("isDefault").toString());
        if (isDefault) {
            addrRepo.findByUserIdOrderByIsDefaultDescCreatedAtDesc(userId).forEach(a -> { a.setIsDefault(false); addrRepo.save(a); });
        }
        addr.setIsDefault(isDefault);
        if (id == null) addr.setCreatedAt(LocalDateTime.now());
        addrRepo.save(addr);
        r.put("success", true); r.put("addressId", addr.getId());
        return ResponseEntity.ok(r);
    }

    @PostMapping("/delete")
    public ResponseEntity<Map<String, Object>> delete(@RequestBody Map<String, Long> body) {
        Map<String, Object> r = new HashMap<>();
        addrRepo.deleteById(body.get("addressId"));
        r.put("success", true);
        return ResponseEntity.ok(r);
    }
}
