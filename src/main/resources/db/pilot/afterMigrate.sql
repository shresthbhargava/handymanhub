-- ══════════════════════════════════════════════════════════════════
--  HunarSetu: remove the demo data from the pilot database
-- ══════════════════════════════════════════════════════════════════
--
-- A Flyway SQL callback, not a migration. Only the pilot profile (a server
-- with real participants) adds classpath:db/pilot to spring.flyway.locations. Flyway runs this
-- after every migrate, writes no history row and keeps no checksum, so it can
-- change without breaking validation, and an image without it still starts.
--
-- V7, V9 and V10 seed 4 contractors, 7 workers, 5 customers, 6 bookings and the
-- workers' skills. Phones are unique, so a real worker who shares a demo phone
-- could not be onboarded.
--
-- What it must never do:
--   - delete a real row: a seed row matches only on both the name and the phone
--     V7 gave it, written out literally below;
--   - delete a demo listing an onboarding has linked to a worker profile, or the
--     contractor that listing points at;
--   - touch skills, which the real catalogue uses.
-- Running it again changes nothing.
--
-- Portable to H2 (MODE=MySQL) and MySQL 8.4: only single-table DELETEs, never
-- a multi-table DELETE ... JOIN (H2 rejects it) and never a subquery on the
-- table being deleted from (MySQL error 1093).

-- 1a. Reviews by a seed customer.
DELETE FROM reviews
WHERE EXISTS (SELECT 1 FROM customers c
              WHERE c.id = reviews.customer_id
                AND ((c.name = 'Priya Sharma' AND c.phone = '9811223344')
                  OR (c.name = 'Arjun Mehta'  AND c.phone = '9822334455')
                  OR (c.name = 'Sunita Verma' AND c.phone = '9833445566')
                  OR (c.name = 'Rahul Bose'   AND c.phone = '9844556677')
                  OR (c.name = 'Meera Iyer'   AND c.phone = '9855667788')));

-- 1b. Reviews of a seed customer's booking, should one name someone else.
DELETE FROM reviews
WHERE EXISTS (SELECT 1 FROM bookings b JOIN customers c ON c.id = b.customer_id
              WHERE b.id = reviews.booking_id
                AND ((c.name = 'Priya Sharma' AND c.phone = '9811223344')
                  OR (c.name = 'Arjun Mehta'  AND c.phone = '9822334455')
                  OR (c.name = 'Sunita Verma' AND c.phone = '9833445566')
                  OR (c.name = 'Rahul Bose'   AND c.phone = '9844556677')
                  OR (c.name = 'Meera Iyer'   AND c.phone = '9855667788')));

-- 1c. Evidence of a seed customer's booking (only from a run without the pilot
-- profile): it stays, without the booking, which V31's foreign key would
-- otherwise keep.
UPDATE evidence SET booking_id = NULL
WHERE EXISTS (SELECT 1 FROM bookings b JOIN customers c ON c.id = b.customer_id
              WHERE b.id = evidence.booking_id
                AND ((c.name = 'Priya Sharma' AND c.phone = '9811223344')
                  OR (c.name = 'Arjun Mehta'  AND c.phone = '9822334455')
                  OR (c.name = 'Sunita Verma' AND c.phone = '9833445566')
                  OR (c.name = 'Rahul Bose'   AND c.phone = '9844556677')
                  OR (c.name = 'Meera Iyer'   AND c.phone = '9855667788')));

-- 1d. Bookings of a seed customer.
DELETE FROM bookings
WHERE EXISTS (SELECT 1 FROM customers c
              WHERE c.id = bookings.customer_id
                AND ((c.name = 'Priya Sharma' AND c.phone = '9811223344')
                  OR (c.name = 'Arjun Mehta'  AND c.phone = '9822334455')
                  OR (c.name = 'Sunita Verma' AND c.phone = '9833445566')
                  OR (c.name = 'Rahul Bose'   AND c.phone = '9844556677')
                  OR (c.name = 'Meera Iyer'   AND c.phone = '9855667788')));

-- 2. Skills of seed workers that no worker profile links to.
DELETE FROM worker_skills
WHERE EXISTS (SELECT 1 FROM workers w
              WHERE w.id = worker_skills.worker_id
                AND ((w.name = 'Suresh Chauhan' AND w.phone = '9611001122')
                  OR (w.name = 'Dinesh Rajput'  AND w.phone = '9622002233')
                  OR (w.name = 'Raju Prasad'    AND w.phone = '9633003344')
                  OR (w.name = 'Gurdeep Sandhu' AND w.phone = '9644004455')
                  OR (w.name = 'Sunil Bijlee'   AND w.phone = '9655005566')
                  OR (w.name = 'Karim Plumber'  AND w.phone = '9666006677')
                  OR (w.name = 'Geeta Bai'      AND w.phone = '9677007788'))
                AND NOT EXISTS (SELECT 1 FROM worker_profiles wp WHERE wp.worker_id = w.id));

-- 3. Seed workers that are unlinked and that no remaining booking or review names.
DELETE FROM workers
WHERE ((workers.name = 'Suresh Chauhan' AND workers.phone = '9611001122')
    OR (workers.name = 'Dinesh Rajput'  AND workers.phone = '9622002233')
    OR (workers.name = 'Raju Prasad'    AND workers.phone = '9633003344')
    OR (workers.name = 'Gurdeep Sandhu' AND workers.phone = '9644004455')
    OR (workers.name = 'Sunil Bijlee'   AND workers.phone = '9655005566')
    OR (workers.name = 'Karim Plumber'  AND workers.phone = '9666006677')
    OR (workers.name = 'Geeta Bai'      AND workers.phone = '9677007788'))
  AND NOT EXISTS (SELECT 1 FROM worker_profiles wp WHERE wp.worker_id = workers.id)
  AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.worker_id = workers.id)
  AND NOT EXISTS (SELECT 1 FROM reviews r WHERE r.worker_id = workers.id);

-- 4. Seed customers that no remaining booking or review names.
DELETE FROM customers
WHERE ((customers.name = 'Priya Sharma' AND customers.phone = '9811223344')
    OR (customers.name = 'Arjun Mehta'  AND customers.phone = '9822334455')
    OR (customers.name = 'Sunita Verma' AND customers.phone = '9833445566')
    OR (customers.name = 'Rahul Bose'   AND customers.phone = '9844556677')
    OR (customers.name = 'Meera Iyer'   AND customers.phone = '9855667788'))
  AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.customer_id = customers.id)
  AND NOT EXISTS (SELECT 1 FROM reviews r WHERE r.customer_id = customers.id);

-- 5. Seed contractors that no remaining worker, booking or review names.
DELETE FROM contractors
WHERE ((contractors.name = 'Ramesh Kumar'   AND contractors.phone = '9711001122')
    OR (contractors.name = 'Santosh Yadav'  AND contractors.phone = '9722002233')
    OR (contractors.name = 'Harpreet Singh' AND contractors.phone = '9733003344')
    OR (contractors.name = 'Mohan Lal'      AND contractors.phone = '9744004455'))
  AND NOT EXISTS (SELECT 1 FROM workers w WHERE w.contractor_id = contractors.id)
  AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.contractor_id = contractors.id)
  AND NOT EXISTS (SELECT 1 FROM reviews r WHERE r.contractor_id = contractors.id);
