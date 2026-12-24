import unittest
from unittest.mock import patch
from fastapi import HTTPException
import main
from arcane_model.rescore import validate_scores, feature_value


class ScoreContractTest(unittest.TestCase):
    def test_missing_model_rejected_for_persistent_scores(self):
        with patch.object(main, 'predictor', None):
            with self.assertRaises(HTTPException) as error:
                main.predict_scores(main.ScorePredictBatchRequest(items=[]), x_require_model=True)
            self.assertEqual(error.exception.status_code, 503)

    def test_legacy_empty_batch_remains_supported(self):
        with patch.object(main, 'predictor', None):
            self.assertEqual(main.predict_scores(main.ScorePredictBatchRequest(items=[]), x_require_model=False), [])

    def test_scores_keep_ids_and_zero_and_round_like_java(self):
        self.assertEqual(validate_scores([{'itemId':'b','score':0},{'itemId':'a','score':61.5}], {'a','b'}), {'a':62,'b':0})
        self.assertEqual(feature_value(b'\x00'), 0)
        self.assertEqual(feature_value(b'\x01'), 1)

    def test_bad_batch_cannot_be_persisted(self):
        for response in [[], [{'itemId':'b','score':10}], [{'itemId':'a','score':101}], [{'itemId':'a','score':float('nan')}], [{'itemId':'a','score':True}]]:
            with self.assertRaises(ValueError):
                validate_scores(response, {'a'})


if __name__ == '__main__':
    unittest.main()
