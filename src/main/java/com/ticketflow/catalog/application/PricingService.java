package com.ticketflow.catalog.application;

import com.ticketflow.catalog.domain.Money;
import com.ticketflow.catalog.infrastructure.CatalogMapper;
import com.ticketflow.shared.api.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class PricingService {
    private final CatalogMapper catalog;
    private final VenueCatalog venues;
    public PricingService(CatalogMapper catalog,VenueCatalog venues) { this.catalog=catalog; this.venues=venues; }
    public record Price(String id,String sessionId,String name,String amountMinor,String currency,List<String> sectionIds) { }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Price create(long sessionId,String name,Money money,List<Long> sectionIds) {
        var observed=catalog.session(sessionId); if(observed==null) throw ApiException.hidden();
        venues.lock(observed.venueId);
        var session=catalog.lockSession(sessionId);
        if(!"DRAFT".equals(session.status)) throw ApiException.conflict("SESSION_FROZEN","Published session pricing is frozen");
        if(name==null || name.isBlank() || name.strip().length()>80 || sectionIds==null || sectionIds.isEmpty() || sectionIds.size()>100
                || new HashSet<>(sectionIds).size()!=sectionIds.size()) throw ApiException.invalid("Invalid price tier or section set");
        if(catalog.prices(sessionId).size()>=100) throw ApiException.conflict("PRICE_LIMIT","Session price tier limit reached");
        Set<Long> available=new HashSet<>(); for(var section:venues.layout(session.venueId).sections()) available.add(Ids.parse(section.id()));
        if(!available.containsAll(sectionIds)) throw ApiException.invalid("Every section must belong to the session venue");
        var row=new CatalogMapper.PriceRow(); row.sessionId=sessionId; row.name=name.strip(); row.amountMinor=money.amountMinor(); row.currency=money.currency();
        try {
            catalog.insertPrice(row);
            for(long sectionId:sectionIds.stream().sorted().toList()) catalog.mapPrice(sessionId,sectionId,row.id);
        } catch(DuplicateKeyException duplicate) { throw ApiException.conflict("PRICE_EXISTS","Price name or section mapping already exists"); }
        return new Price(row.id.toString(),Long.toString(sessionId),row.name,Long.toString(row.amountMinor),row.currency,sectionIds.stream().map(String::valueOf).toList());
    }
    public List<Price> list(long sessionId) {
        if(catalog.session(sessionId)==null) throw ApiException.hidden();
        var mappings=catalog.mappings(sessionId);
        return catalog.prices(sessionId).stream().map(row->new Price(row.id.toString(),Long.toString(sessionId),row.name,Long.toString(row.amountMinor),row.currency,
                mappings.stream().filter(mapping->mapping.priceTierId()==row.id).map(mapping->Long.toString(mapping.sectionId())).toList())).toList();
    }
}
