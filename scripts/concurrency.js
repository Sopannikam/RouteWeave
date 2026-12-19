import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

export const options = {
  scenarios: { same_seat: { executor: 'per-vu-iterations', vus: 100, iterations: 1, maxDuration: '45s' } },
  thresholds: { booking_winners: ['count==1'], booking_conflicts: ['count==99'], checks: ['rate==1'] },
};
const winners = new Counter('booking_winners');
const conflicts = new Counter('booking_conflicts');
export default function () {
  const legs = [{bus:'RW101',seat:1,start:0,end:1},{bus:'RW202',seat:1,start:0,end:1}];
  const res = http.post((__ENV.BASE_URL || 'http://127.0.0.1:8080')+'/api/holds',JSON.stringify(legs),{
    headers:{'Content-Type':'application/json',Authorization:'Bearer '+__ENV.TOKEN},
  });
  winners.add(res.status===200||res.status===201 ? 1 : 0);
  conflicts.add(res.status===409 ? 1 : 0);
  check(res,{'successful hold or clean conflict':r=>r.status===200||r.status===201||r.status===409});
}
