import unittest
from types import SimpleNamespace as NS
from arcane_model.prepare import strict_rows

class StrictLabelsTest(unittest.TestCase):
    def fixture(self):
        rows=[dict(match_riot_id='KR_1',match_participant_id=i,game_name=f'p{i}',tag_line='KR1',kills=i,deaths=1,assists=2) for i in range(10)]
        details=[NS(game_name=f'p{i}',tag_line='KR1',kills=i,deaths=1,assists=2,score=60,rank=i+1,participant_index=i) for i in range(10)]
        return NS(match_riot_id='KR_1',participants=details,page_url='',card_index=0),rows
    def test_ten_unique_labels(self):
        card,rows=self.fixture();out=strict_rows(card,rows)
        self.assertEqual(10,len(out));self.assertEqual(10,len({r['match_participant_id'] for r in out}))
    def test_mismatched_match_rejected(self):
        card,rows=self.fixture();card.match_riot_id='KR_2';self.assertEqual([],strict_rows(card,rows))
    def test_duplicate_identity_rejected(self):
        card,rows=self.fixture();card.participants[1]=card.participants[0];self.assertEqual([],strict_rows(card,rows))
    def test_ambiguous_kda_rejected(self):
        card,rows=self.fixture();rows[1]['kills']=0;card.participants[0].game_name=None
        self.assertEqual([],strict_rows(card,rows))
    def test_incomplete_match_rejected(self):
        card,rows=self.fixture();card.participants.pop();self.assertEqual([],strict_rows(card,rows))
    def test_out_of_range_score_rejected(self):
        card,rows=self.fixture();card.participants[0].score=101;self.assertEqual([],strict_rows(card,rows))

class TrainingBackupTest(unittest.TestCase):
    def test_train_evaluate_and_restore_backup(self):
        import tempfile, csv
        from pathlib import Path
        from arcane_model.features import default_feature_spec
        from arcane_model.prepare import train_and_backup
        spec=default_feature_spec()
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);out=root/'test-run';out.mkdir();path=root/'fixture.csv'
            rows=[]
            for i in range(50):
                row={f:float(i%7) for f in spec.numeric_features}
                row.update({f:'TEST' for f in spec.categorical_features})
                row.update(match_participant_id=i,match_riot_id='SYNTHETIC_'+str(i//10),source_score=40+i%30,win=i%2)
                rows.append(row)
            with path.open('w') as f:
                writer=csv.DictWriter(f,fieldnames=list(rows[0]));writer.writeheader();writer.writerows(rows)
            state={};args=NS(target_rows=50,backup=str(root/'backup'))
            train_and_backup(args,path,out,state,lambda:None)
            self.assertEqual('COMPLETED',state['phase'])
            self.assertEqual(0,state['evaluation']['match_overlap'])
            self.assertTrue(Path(state['backup']).exists())
            self.assertFalse(state['evaluation']['deployed'])

class LabelRetryTest(unittest.TestCase):
    def test_timeout_then_success(self):
        import requests
        from unittest.mock import Mock
        from arcane_model.prepare import fetch_label_response
        session=Mock();response=Mock(status_code=200)
        session.get.side_effect=[requests.ReadTimeout(),response]
        delay=Mock()
        self.assertIs(response,fetch_label_response(session,'KR_1',delay))
        self.assertEqual(2,session.get.call_count);delay.assert_called_once_with(5)
    def test_timeout_is_bounded(self):
        import requests
        from unittest.mock import Mock
        from arcane_model.prepare import fetch_label_response
        session=Mock();session.get.side_effect=requests.ReadTimeout()
        with self.assertRaises(requests.ReadTimeout):fetch_label_response(session,'KR_1',Mock())
        self.assertEqual(3,session.get.call_count)
    def test_rate_limit_and_forbidden_not_retried(self):
        from unittest.mock import Mock
        from arcane_model.prepare import fetch_label_response
        for code in (401,403,429):
            session=Mock();session.get.return_value=Mock(status_code=code)
            self.assertEqual(code,fetch_label_response(session,'KR_1',Mock()).status_code)
            self.assertEqual(1,session.get.call_count)
    def test_server_error_then_success(self):
        from unittest.mock import Mock
        from arcane_model.prepare import fetch_label_response
        session=Mock();session.get.side_effect=[Mock(status_code=503),Mock(status_code=200)]
        self.assertEqual(200,fetch_label_response(session,'KR_1',Mock()).status_code)
        self.assertEqual(2,session.get.call_count)

if __name__=='__main__':unittest.main()
