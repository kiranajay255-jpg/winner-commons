from lockscreen601 import parse, summarize
import unittest


class SampleTests(unittest.TestCase):
    def test_observations(self):
        raw=('mWakefulness=Dozing\nmLastWakeTime=100\nmLastSleepTime=200\n'
             '  JOB #u0a111/45017: abc cn.winnerclub.assistant.pilot/.CloudJob\n'
             '    Last successful run: 2026-12-31 16:13:37\n'
             '  JOB #u0a111/50017: abc cn.winnerclub.assistant.pilot/.CloudJob\n'
             '    Last successful run: 2026-12-31 16:15:37\n  USB powered: true\n')
        row=parse(raw.replace('\n','\r\r\n'))
        self.assertEqual(row['success'],'2026-12-31 16:13:37')
        self.assertFalse(parse(raw.replace('/45017','/45018'))['registered'])
        rows=[dict(row,elapsed=i*180) for i in range(46)]
        self.assertTrue(summarize(rows)['screen_history_consistent'])
        self.assertTrue(summarize(rows)['external_power_or_unknown'])
        self.assertEqual(summarize(rows)['scheduler_success_changes'],0)
        self.assertFalse(summarize(rows[:-1])['screen_history_consistent'])
        rows[-1]['success']='2026-12-31 17:15:37'
        self.assertEqual(summarize(rows)['scheduler_success_changes'],1)
        rows[1]['wake']='300'
        self.assertFalse(summarize(rows)['screen_history_consistent'])
        del rows[1]
        self.assertFalse(summarize(rows)['screen_history_consistent'])
