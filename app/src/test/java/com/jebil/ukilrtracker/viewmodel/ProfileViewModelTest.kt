package com.jebil.ukilrtracker.viewmodel

import com.jebil.ukilrtracker.data.dao.ProfileDao
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.VisaType
import com.jebil.ukilrtracker.data.repository.ProfileRepository
import com.jebil.ukilrtracker.util.PreferencesManager
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val profileDao = mockk<ProfileDao>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private lateinit var repository: ProfileRepository
    private lateinit var viewModel: ProfileViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { profileDao.getAllProfiles() } returns flowOf(emptyList())
        repository = ProfileRepository(profileDao)
        viewModel = ProfileViewModel(repository, preferencesManager)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `isPro is true by default`() {
        assertTrue(viewModel.isPro.value)
    }

    @Test
    fun `addProfile calls repository insertProfile`() = runTest {
        val arrivalDate = LocalDate.of(2022, 1, 1)
        coEvery { profileDao.insertProfile(any()) } returns 1L

        viewModel.addProfile(
            name = "Test User",
            dateOfArrival = arrivalDate,
            passportNumber = "P12345",
            nationality = "British",
            dateOfBirth = LocalDate.of(1990, 5, 15),
            visaType = VisaType.SKILLED_WORKER
        )

        testDispatcher.scheduler.advanceUntilIdle()

        coVerify {
            profileDao.insertProfile(match {
                it.name == "Test User" &&
                it.dateOfArrival == arrivalDate &&
                it.passportNumber == "P12345" &&
                it.visaType == VisaType.SKILLED_WORKER
            })
        }
    }

    @Test
    fun `deleteProfile calls repository deleteProfile`() = runTest {
        val profile = Profile(id = 10, name = "To Delete", dateOfArrival = LocalDate.now())
        coEvery { profileDao.deleteProfile(any()) } just Runs

        viewModel.deleteProfile(profile)
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { profileDao.deleteProfile(profile) }
    }

    @Test
    fun `getProfileById returns flow from repository`() = runTest {
        val profile = Profile(id = 5, name = "Existing Profile", dateOfArrival = LocalDate.now())
        every { profileDao.getProfileById(5) } returns flowOf(profile)

        val flowResult = viewModel.getProfileById(5)
        
        flowResult.collect { result ->
            assertEquals(profile, result)
        }
    }
}
