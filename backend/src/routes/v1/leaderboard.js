import express from 'express';
import { query } from '../../db/pool.js';
import { optionalAuth, requireAuth } from '../../middleware/auth.js';
import { asyncHandler } from '../../middleware/errorHandler.js';

const router = express.Router();

const PERIOD_SQL = {
  TODAY: `AND r.updated_at >= NOW() - INTERVAL '1 day'`,
  THIS_WEEK: `AND r.updated_at >= NOW() - INTERVAL '7 days'`,
  THIS_MONTH: `AND r.updated_at >= NOW() - INTERVAL '30 days'`,
  ALL_TIME: ''
};

function computeScore(row, category) {
  const beneficiaries = Number(row.beneficiaries_helped);
  const confirmed = Number(row.confirmed_records);
  const completed = Number(row.completed_requests);
  switch (category) {
    case 'BENEFICIARIES_HELPED':
      return beneficiaries;
    case 'CONFIRMED_ASSISTANCE':
      return confirmed;
    case 'COMPLETED_REQUESTS':
      return completed;
    case 'COMMUNITY_CHAMPIONS':
    default:
      return beneficiaries * 3 + confirmed * 2 + completed * 2;
  }
}

function formatLeaderboardRow(row, rank, category) {
  const isAnonymous = row.recognition_preference === 'ANONYMOUS';
  return {
    rank,
    userId: isAnonymous ? `anon_${rank}` : row.donor_id,
    displayName: isAnonymous ? 'Anonymous Supporter' : row.display_name,
    isAnonymous,
    city: row.city || '',
    state: row.state || '',
    beneficiariesHelped: Number(row.beneficiaries_helped),
    mutuallyConfirmedCount: Number(row.confirmed_records),
    completedRequestsCount: Number(row.completed_requests),
    rankingScore: computeScore(row, category)
  };
}

router.get('/', optionalAuth, asyncHandler(async (req, res) => {
  const scope = String(req.query.scope || 'NATIONAL').toUpperCase();
  const category = String(req.query.category || 'COMMUNITY_CHAMPIONS').toUpperCase();
  const period = String(req.query.period || 'ALL_TIME').toUpperCase();
  const state = req.query.state ? String(req.query.state).trim() : null;
  const city = req.query.city ? String(req.query.city).trim() : null;
  const page = Math.max(1, Number(req.query.page || 1));
  const limit = Math.min(50, Math.max(1, Number(req.query.limit || 25)));

  const periodClause = PERIOD_SQL[period] ?? '';
  const params = [];
  const geoConditions = [];

  if (scope === 'STATE' && state) {
    params.push(state);
    geoConditions.push(`LOWER(u.state) = LOWER($${params.length})`);
  } else if (scope === 'CITY' && city) {
    params.push(city);
    geoConditions.push(`LOWER(u.city) = LOWER($${params.length})`);
  }

  const geoSql = geoConditions.length > 0 ? `AND ${geoConditions.join(' AND ')}` : '';

  // Strictly counts ONLY mutually confirmed or documented settlements from active non-opted-out donors.
  // Zero beneficiary PII is ever queried or exposed.
  const rowsRes = await query(
    `SELECT u.id AS donor_id,
            u.display_name,
            u.city,
            u.state,
            u.recognition_preference,
            COUNT(DISTINCT r.beneficiary_id) AS beneficiaries_helped,
            COUNT(r.id) AS confirmed_records,
            COUNT(DISTINCT CASE WHEN ar.assistance_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED', 'CLOSED') THEN ar.id END) AS completed_requests
     FROM assistance_records r
     JOIN users u ON u.id = r.donor_id
     JOIN assistance_requests ar ON ar.id = r.assistance_request_id
     WHERE r.confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT')
       AND r.donor_confirmation = TRUE
       AND r.beneficiary_confirmation = TRUE
       AND u.account_status = 'ACTIVE'
       AND u.recognition_preference <> 'OPT_OUT'
       ${periodClause}
       ${geoSql}
     GROUP BY u.id, u.display_name, u.city, u.state, u.recognition_preference`,
    params
  );

  const sorted = [...rowsRes.rows].sort((a, b) => {
    const scoreDiff = computeScore(b, category) - computeScore(a, category);
    if (scoreDiff !== 0) return scoreDiff;
    return Number(b.beneficiaries_helped) - Number(a.beneficiaries_helped);
  });

  const total = sorted.length;
  const offset = (page - 1) * limit;
  const items = sorted
    .slice(offset, offset + limit)
    .map((row, index) => formatLeaderboardRow(row, offset + index + 1, category));

  res.json({
    scope,
    category,
    period,
    items,
    page,
    limit,
    total,
    hasMore: offset + limit < total
  });
}));

router.get('/hall-of-fame', optionalAuth, asyncHandler(async (req, res) => {
  const userState = req.query.state ? String(req.query.state).trim() : req.user?.state || null;
  const userCity = req.query.city ? String(req.query.city).trim() : req.user?.city || null;

  async function topOne({ period = 'ALL_TIME', state = null, city = null, title, subtitle }) {
    const periodClause = PERIOD_SQL[period] ?? '';
    const params = [];
    const conds = [];
    if (state) {
      params.push(state);
      conds.push(`LOWER(u.state) = LOWER($${params.length})`);
    }
    if (city) {
      params.push(city);
      conds.push(`LOWER(u.city) = LOWER($${params.length})`);
    }
    const geoSql = conds.length > 0 ? `AND ${conds.join(' AND ')}` : '';
    const resRows = await query(
      `SELECT u.id AS donor_id, u.display_name, u.city, u.state, u.recognition_preference,
              COUNT(DISTINCT r.beneficiary_id) AS beneficiaries_helped,
              COUNT(r.id) AS confirmed_records
       FROM assistance_records r
       JOIN users u ON u.id = r.donor_id
       WHERE r.confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT')
         AND r.donor_confirmation = TRUE
         AND r.beneficiary_confirmation = TRUE
         AND u.account_status = 'ACTIVE'
         AND u.recognition_preference <> 'OPT_OUT'
         ${periodClause}
         ${geoSql}
       GROUP BY u.id, u.display_name, u.city, u.state, u.recognition_preference
       ORDER BY COUNT(DISTINCT r.beneficiary_id) DESC, COUNT(r.id) DESC
       LIMIT 1`,
      params
    );
    const top = resRows.rows[0];
    if (!top) return null;
    const isAnon = top.recognition_preference === 'ANONYMOUS';
    return {
      categoryTitle: title,
      subtitle,
      displayName: isAnon ? 'Anonymous Supporter' : top.display_name,
      city: top.city || '',
      state: top.state || '',
      beneficiariesHelped: Number(top.beneficiaries_helped),
      mutuallyConfirmedCount: Number(top.confirmed_records),
      isAnonymous: isAnon
    };
  }

  const candidates = await Promise.all([
    topOne({ period: 'TODAY', title: "Today's Top Helper", subtitle: 'Leading kindness today' }),
    topOne({ period: 'THIS_WEEK', title: 'Weekly Champion', subtitle: 'Most confirmed help this week' }),
    topOne({ period: 'THIS_MONTH', title: 'Monthly Champion', subtitle: 'Consistent community support' }),
    userCity ? topOne({ city: userCity, title: `${userCity} Hero`, subtitle: 'Top supporter in your city' }) : Promise.resolve(null),
    userState ? topOne({ state: userState, title: `${userState} Leader`, subtitle: 'Top supporter in your state' }) : Promise.resolve(null),
    topOne({ period: 'ALL_TIME', title: 'National Champion', subtitle: 'All-time community impact' })
  ]);

  res.json({
    items: candidates.filter(Boolean)
  });
}));

router.get('/achievements/me', requireAuth, asyncHandler(async (req, res) => {
  const statsRes = await query(
    `SELECT COUNT(DISTINCT beneficiary_id) AS beneficiaries_helped,
            COUNT(id) AS confirmed_records
     FROM assistance_records
     WHERE donor_id = $1
       AND confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT')
       AND donor_confirmation = TRUE
       AND beneficiary_confirmation = TRUE`,
    [req.user.id]
  );

  const beneficiaries = Number(statsRes.rows[0]?.beneficiaries_helped || 0);
  const confirmed = Number(statsRes.rows[0]?.confirmed_records || 0);
  const achievements = [];

  if (confirmed >= 1) {
    achievements.push({
      id: 'first_confirmed_help',
      title: 'First Confirmed Assistance',
      subtitle: 'Completed your first mutually confirmed direct bill support',
      beneficiariesHelped: beneficiaries,
      confirmedCount: confirmed
    });
  }
  if (beneficiaries >= 3) {
    achievements.push({
      id: 'community_pillar',
      title: 'Community Pillar',
      subtitle: `Directly supported ${beneficiaries} verified community members`,
      beneficiariesHelped: beneficiaries,
      confirmedCount: confirmed
    });
  }
  if (confirmed >= 10) {
    achievements.push({
      id: 'shyaam_champion',
      title: 'Shyaam Humanitarian Champion',
      subtitle: 'Reached 10+ mutually confirmed assistance milestones',
      beneficiariesHelped: beneficiaries,
      confirmedCount: confirmed
    });
  }

  res.json({
    beneficiariesHelped: beneficiaries,
    mutuallyConfirmedCount: confirmed,
    achievements
  });
}));

export default router;
